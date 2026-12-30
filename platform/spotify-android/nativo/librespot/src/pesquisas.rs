//! O que só os apps do Spotify leem sobre uma música: a rádio, a letra e os créditos.

use librespot_core::error::ErrorKind;
use librespot_core::{Error, Session, SpotifyId, SpotifyUri};
use log::warn;
use serde_json::{Value, json};

use crate::avisos::emit;

/// O mesmo tamanho que o app manda nas listas soltas.
const MAX_RADIO: usize = 50;

/// Responde em segundo plano, com o número do pedido. `value` nulo quer dizer que o Spotify não tem isso.
pub fn answer(session: Session, command: &Value) {
    let (id, about) = (command["id"].clone(), command["about"].as_str().unwrap_or_default().to_owned());
    let uri = command["uri"].as_str().unwrap_or_default().to_owned();
    tokio::spawn(async move {
        emit(match read(&session, &about, &uri).await {
            Ok(value) => json!({ "type": "answer", "id": id, "value": value }),
            Err(e) if e.kind == ErrorKind::NotFound => json!({ "type": "answer", "id": id, "value": null }),
            Err(e) => {
                warn!("{about}: {e}");
                json!({ "type": "answer", "id": id, "failed": true })
            }
        });
    });
}

async fn read(session: &Session, about: &str, uri: &str) -> Result<Value, Error> {
    let track = SpotifyUri::from_uri(uri)?;
    match about {
        "radio" => radio(session, &track).await,
        "lyrics" => json(session.spclient().get_lyrics(&SpotifyId::try_from(&track)?).await?),
        "credits" => {
            let path = format!("/track-credits-view/v0/experimental/{}/credits", SpotifyId::try_from(&track)?.to_base62());
            json(session.spclient().request_as_json(&http::Method::GET, &path, None, None).await?)
        }
        _ => Err(Error::invalid_argument(format!("pergunta desconhecida: {about}"))),
    }
}

fn json(answer: impl AsRef<[u8]>) -> Result<Value, Error> {
    // Uma resposta vazia também é "não tem".
    if answer.as_ref().is_empty() { Ok(Value::Null) } else { Ok(serde_json::from_slice(answer.as_ref())?) }
}

/// A playlist que o Spotify monta a partir da música, já aberta. A própria música vai na frente.
async fn radio(session: &Session, track: &SpotifyUri) -> Result<Value, Error> {
    let answer = json(session.spclient().get_radio_for_track(track).await?)?;
    let Some(playlist) = station(&answer) else { return Ok(Value::Null) };
    let context = session.spclient().get_context(&playlist).await?;
    let found = context.pages.iter().flat_map(|page| page.tracks.iter()).filter_map(|track| track.uri.clone());
    Ok(json!({ "uris": order(&track.to_uri(), found) }))
}

fn station(answer: &Value) -> Option<String> {
    answer["mediaItems"].as_array()?.iter().find_map(|item| item["uri"].as_str()).map(str::to_owned)
}

fn order(first: &str, found: impl Iterator<Item = String>) -> Vec<String> {
    let mut uris = vec![first.to_owned()];
    for uri in found {
        if uri.starts_with("spotify:track:") && !uris.contains(&uri) {
            uris.push(uri);
        }
    }
    uris.truncate(MAX_RADIO);
    uris
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn radio_starts_with_the_song_and_never_repeats() {
        let found = ["spotify:track:b", "spotify:track:a", "spotify:track:b", "spotify:delimiter", "spotify:track:c"].map(str::to_owned);
        assert_eq!(order("spotify:track:a", found.into_iter()), ["spotify:track:a", "spotify:track:b", "spotify:track:c"]);
    }

    #[test]
    fn station_is_the_first_playlist() {
        assert_eq!(station(&json!({ "total": 1, "mediaItems": [{ "uri": "spotify:playlist:x" }] })).unwrap(), "spotify:playlist:x");
        assert!(station(&json!({ "mediaItems": [] })).is_none());
    }

    #[test]
    fn empty_answer_means_nothing_there() {
        assert!(json(b"").unwrap().is_null());
        assert!(json(b"<html>").is_err());
    }
}
