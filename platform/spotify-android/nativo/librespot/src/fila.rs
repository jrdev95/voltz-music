//! A fila, com nome, artista e capa. O librespot só conhece os endereços das próximas músicas.

use std::collections::HashMap;
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};

use futures_util::{StreamExt, stream};
use librespot_core::{Error, Session, SpotifyUri};
use librespot_metadata::audio::AudioItem;
use librespot_metadata::{Metadata, Track};
use librespot_protocol::extended_metadata::{BatchedEntityRequest, EntityRequest, ExtensionQuery};
use librespot_protocol::extension_kind::ExtensionKind;
use log::warn;
use protobuf::{EnumOrUnknown, Message};
use serde_json::{Value, json};

use crate::avisos::{emit, item, track_item};

/// O bastante para as listas de uma sessão longa, sem crescer para sempre.
const MAX_KNOWN: usize = 3_000;
/// Com pelo menos estas primeiras conhecidas, a fila já aparece enquanto as outras chegam.
const ENOUGH: usize = 8;
const EPISODES_AT_ONCE: usize = 4;

#[derive(Default)]
struct State {
    uris: Option<Vec<String>>,
    /// Nulo para as que o Spotify não descreve, para não perguntar de novo.
    known: HashMap<String, Value>,
}

/// Mostra a ordem nova na hora e pergunta ao Spotify só o que ainda não conhece, tudo num pedido.
#[derive(Clone, Default)]
pub struct Queue(Arc<Mutex<State>>);

impl Queue {
    fn lock(&self) -> MutexGuard<'_, State> {
        self.0.lock().unwrap_or_else(PoisonError::into_inner)
    }

    /// O librespot repete a fila a cada aviso: só interessa quando ela muda.
    pub fn show(&self, session: &Session, uris: impl Iterator<Item = String>) {
        let uris = playable(uris);
        if self.lock().uris.as_ref() != Some(&uris) {
            self.lock().uris = Some(uris);
            self.tell(session);
        }
    }

    /// O app começou outra lista: a próxima fila vale mesmo que seja igual.
    pub fn forget(&self) {
        self.lock().uris = None;
    }

    /// Conta a fila atual ao app.
    pub fn tell(&self, session: &Session) {
        let state = self.lock();
        let Some(uris) = state.uris.clone() else { return };
        let missing = missing(&uris, &state.known);
        if missing.is_empty() || uris.iter().take_while(|uri| state.known.contains_key(*uri)).count() >= ENOUGH {
            emit(event(&uris, &state.known));
        }
        drop(state);
        if missing.is_empty() {
            return;
        }
        let (queue, session) = (self.clone(), session.clone());
        tokio::spawn(async move {
            let found = describe(&session, &missing).await;
            let mut state = queue.lock();
            let failed = match found {
                Ok(found) => {
                    if state.known.len() > MAX_KNOWN {
                        state.known.clear();
                    }
                    state.known.extend(missing.into_iter().map(|uri| (uri, Value::Null)));
                    state.known.extend(found);
                    false
                }
                Err(e) => {
                    warn!("fila: {e}");
                    true
                }
            };
            // A fila mudou de novo nesse meio-tempo: a resposta que vale é a outra.
            if state.uris.as_ref() != Some(&uris) {
                return;
            }
            // Sem os nomes, o app ainda pode ler a fila pela Web API.
            emit(if failed { json!({ "type": "queue_stale" }) } else { event(&uris, &state.known) });
        });
    }
}

/// Repetindo a lista, há um marcador entre uma volta e outra.
fn playable(uris: impl Iterator<Item = String>) -> Vec<String> {
    uris.filter(|uri| uri.starts_with("spotify:track:") || uri.starts_with("spotify:episode:")).collect()
}

fn missing(uris: &[String], known: &HashMap<String, Value>) -> Vec<String> {
    let mut missing: Vec<String> = uris.iter().filter(|uri| !known.contains_key(*uri)).cloned().collect();
    missing.sort_unstable();
    missing.dedup();
    missing
}

/// Vai até a primeira ainda desconhecida. A mesma música pode aparecer mais de uma vez, então o número faz parte do nome.
fn event(uris: &[String], known: &HashMap<String, Value>) -> Value {
    let mut times: HashMap<&str, u32> = HashMap::new();
    let upcoming: Vec<Value> = uris
        .iter()
        .map_while(|uri| known.get(uri).map(|item| (uri, item)))
        .filter(|(_, item)| !item.is_null())
        .map(|(uri, item)| {
            let time = times.entry(uri).or_default();
            *time += 1;
            json!({ "uid": format!("{uri}#{time}"), "item": item })
        })
        .collect();
    json!({ "type": "queue_changed", "upcoming": upcoming })
}

async fn describe(session: &Session, uris: &[String]) -> Result<Vec<(String, Value)>, Error> {
    let (tracks, episodes): (Vec<_>, Vec<_>) = uris.iter().partition(|uri| uri.starts_with("spotify:track:"));
    let mut found = Vec::new();
    if !tracks.is_empty() {
        let query = ExtensionQuery { extension_kind: EnumOrUnknown::new(ExtensionKind::TRACK_V4), ..Default::default() };
        let entity_request = tracks.into_iter().map(|uri| EntityRequest { entity_uri: uri.clone(), query: vec![query.clone()], ..Default::default() }).collect();
        let answer = session.spclient().get_extended_metadata(BatchedEntityRequest { entity_request, ..Default::default() }).await?;
        for data in answer.extended_metadata.into_iter().flat_map(|array| array.extension_data) {
            if let Some(item) = data.extension_data.as_ref().and_then(|bytes| read(&data.entity_uri, &bytes.value)) {
                found.push((data.entity_uri, item));
            }
        }
    }
    let episodes: Vec<String> = episodes.into_iter().cloned().collect();
    let episodes = episodes.into_iter().map(|uri| async move {
        let audio = AudioItem::get_file(session, SpotifyUri::from_uri(&uri).ok()?).await.ok()?;
        Some((uri, item(&audio)))
    });
    found.extend(stream::iter(episodes).buffered(EPISODES_AT_ONCE).filter_map(|episode| async { episode }).collect::<Vec<_>>().await);
    Ok(found)
}

fn read(uri: &str, bytes: &[u8]) -> Option<Value> {
    let message = <Track as Metadata>::Message::parse_from_bytes(bytes).ok()?;
    let track = Track::parse(&message, &SpotifyUri::from_uri(uri).ok()?).ok()?;
    Some(track_item(uri, &track))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn uris(ids: &[&str]) -> Vec<String> {
        ids.iter().map(|id| format!("spotify:track:{id}")).collect()
    }

    fn known(ids: &[&str]) -> HashMap<String, Value> {
        uris(ids).into_iter().map(|uri| (uri.clone(), json!({ "uri": uri }))).collect()
    }

    fn shown(event: &Value) -> Vec<&str> {
        event["upcoming"].as_array().unwrap().iter().map(|entry| entry["uid"].as_str().unwrap()).collect()
    }

    #[test]
    fn keeps_the_order_and_tells_repeated_songs_apart() {
        let event = event(&uris(&["b", "a", "b"]), &known(&["a", "b"]));
        assert_eq!(shown(&event), ["spotify:track:b#1", "spotify:track:a#1", "spotify:track:b#2"]);
    }

    #[test]
    fn stops_at_the_first_unknown_and_hides_the_ones_without_description() {
        let mut known = known(&["a", "c"]);
        known.insert("spotify:track:b".into(), Value::Null);
        assert_eq!(shown(&event(&uris(&["a", "b", "c", "d", "a"]), &known)), ["spotify:track:a#1", "spotify:track:c#1"]);
        assert_eq!(missing(&uris(&["d", "a", "b", "d"]), &known), ["spotify:track:d"]);
    }

    #[test]
    fn leaves_the_marker_between_repetitions_out() {
        let list = ["spotify:track:a", "spotify:delimiter", "spotify:episode:b", "spotify:local:c"].map(str::to_owned);
        assert_eq!(playable(list.into_iter()), ["spotify:track:a", "spotify:episode:b"]);
    }

    #[test]
    fn reads_name_artist_album_and_cover() {
        use librespot_protocol::metadata::{Album, Artist, ArtistWithRole, Image, ImageGroup, Track as Message_};
        let mut album = Album::new();
        album.set_gid(vec![1; 16]);
        album.set_name("Disco".into());
        let mut image = Image::new();
        image.set_file_id(vec![0xab; 20]);
        image.set_width(640);
        album.cover_group = Some(ImageGroup { image: vec![image], ..Default::default() }).into();
        let mut artist = Artist::new();
        artist.set_gid(vec![2; 16]);
        artist.set_name("Banda".into());
        let mut role = ArtistWithRole::new();
        role.set_artist_gid(vec![2; 16]);
        role.set_artist_name("Banda".into());
        let mut track = Message_::new();
        track.set_gid(vec![3; 16]);
        track.set_name("Canção".into());
        track.set_duration(200_000);
        track.album = Some(album).into();
        track.artist = vec![artist];
        track.artist_with_role = vec![role];
        let uri = "spotify:track:4uLU6hMCjMI75M1A2tKUQC";
        let item = read(uri, &track.write_to_bytes().unwrap()).unwrap();
        assert_eq!(item["uri"], uri);
        let about = &item["decorations"];
        assert_eq!(about["identity"]["name"], "Canção");
        assert_eq!(about["creators"][0]["entity"]["decorations"]["identity"]["name"], "Banda");
        assert_eq!(about["playback"]["duration_ms"], 200_000);
        assert_eq!(about["visual_identity"]["cover"][0], json!({ "url": format!("https://i.scdn.co/image/{}", "ab".repeat(20)), "size": "large" }));
    }
}
