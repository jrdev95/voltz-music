//! O que os amigos estão ouvindo. A API oficial não mostra; os apps do Spotify leem dos dois endereços abaixo.

use std::collections::HashMap;
use std::collections::HashSet;
use std::sync::{Arc, Mutex, PoisonError};
use std::time::{Duration, Instant};

use futures_util::{StreamExt, stream};
use librespot_core::{Error, Session, SpotifyUri};
use librespot_metadata::audio::AudioItem;
use log::warn;
use serde_json::{Value, json};

use crate::avisos::{emit, item, named};

/// O atual. Diz também quem está ouvindo neste momento, mas só com endereços, sem nomes.
const FEED: &str = "https://spclient.wg.spotify.com/listening-activity/v1/feed";
/// O antigo. Volta vazio nas contas que o Spotify já passou para o atual.
const BUDDY_LIST: &str = "/presence-view/v1/buddylist";
const MAX_FRIENDS: usize = 30;
const AT_ONCE: usize = 4;
/// De quanto em quanto tempo reler quem a pessoa segue, que muda pouco.
const FOLLOWING_FOR: Duration = Duration::from_secs(600);

/// Pessoas e músicas já vistas, para cada consulta pedir só o que é novo.
#[derive(Clone, Default)]
pub struct Known(Arc<Mutex<HashMap<String, Value>>>, Arc<Mutex<Option<(Instant, HashSet<String>)>>>);

impl Known {
    fn get(&self, uri: &str) -> Option<Value> {
        self.0.lock().unwrap_or_else(PoisonError::into_inner).get(uri).cloned()
    }

    fn keep(&self, uri: &str, value: &Value) {
        let mut known = self.0.lock().unwrap_or_else(PoisonError::into_inner);
        if known.len() > 500 {
            known.clear();
        }
        known.insert(uri.to_owned(), value.clone());
    }
}

/// Responde em segundo plano, para não atrasar os comandos do player.
pub fn answer(session: Session, known: Known) {
    tokio::spawn(async move {
        emit(match read(&session, &known).await {
            Ok(friends) => json!({ "type": "friends", "friends": friends }),
            Err(e) => {
                warn!("amigos: {e}");
                json!({ "type": "friends" })
            }
        });
    });
}

async fn read(session: &Session, known: &Known) -> Result<Vec<Value>, Error> {
    let feed = feed(session).await;
    match feed {
        Ok(ref entries) if !entries.is_empty() => {}
        _ => match buddy_list(session).await {
            Ok(old) if !old.is_empty() || feed.is_err() => return Ok(old),
            Err(e) if feed.is_err() => return Err(e),
            _ => {}
        },
    }
    // O feed traz também quem só trocou mensagens com a pessoa.
    let following = following(session, known).await?;
    let entries = feed?.into_iter().filter(|entry| entry["user"]["uri"].as_str().is_some_and(|uri| following.contains(uri))).take(MAX_FRIENDS).map(|entry| complete(session, known, entry));
    Ok(stream::iter(entries).buffered(AT_ONCE).filter_map(|entry| async { entry }).collect().await)
}

async fn following(session: &Session, known: &Known) -> Result<HashSet<String>, Error> {
    let lock = || known.1.lock().unwrap_or_else(PoisonError::into_inner);
    if let Some((_, people)) = lock().as_ref().filter(|(read, _)| read.elapsed() < FOLLOWING_FOR) {
        return Ok(people.clone());
    }
    let answer = session.spclient().get_user_following(&session.username()).await?;
    let people = sort_following(&serde_json::from_slice(&answer)?);
    for (uri, person) in &people {
        if person["name"].is_string() {
            known.keep(uri, person);
        }
    }
    let uris: HashSet<String> = people.into_iter().map(|(uri, _)| uri).collect();
    *lock() = Some((Instant::now(), uris.clone()));
    Ok(uris)
}

/// Só pessoas: a mesma lista traz os artistas seguidos.
fn sort_following(answer: &Value) -> Vec<(String, Value)> {
    let profiles = answer["profiles"].as_array().into_iter().flatten();
    profiles
        .filter_map(|p| {
            let uri = p["uri"].as_str().filter(|uri| uri.starts_with("spotify:user:"))?;
            Some((uri.to_owned(), json!({ "uri": uri, "name": p["name"], "image": p["image_url"] })))
        })
        .collect()
}

/// Pessoa, música e hora, ainda sem nomes: a mais recente de cada pessoa, com quem ouve agora na frente.
async fn feed(session: &Session) -> Result<Vec<Value>, Error> {
    let body = json!({ "unused": true, "resultLimit": 100 }).to_string();
    // Pedido montado aqui: com os parâmetros que o librespot acrescenta, este endereço responde 404.
    let token = session.login5().auth_token().await?;
    let request = http::Request::post(FEED)
        .header("accept", "application/json")
        .header("content-type", "application/json")
        .header("authorization", format!("{} {}", token.token_type, token.access_token))
        .header("client-token", session.spclient().client_token().await?)
        .body(body.into())?;
    let answer = session.http_client().request_body(request).await?;
    Ok(sort_feed(&serde_json::from_slice(&answer)?, &format!("spotify:user:{}", session.username())))
}

fn sort_feed(answer: &Value, me: &str) -> Vec<Value> {
    let mut latest: HashMap<&str, (&str, &Value)> = HashMap::new();
    for entry in answer["entities"].as_array().into_iter().flatten() {
        let person = if entry["followEntity"].is_object() { &entry["followEntity"] } else { &entry["userEntity"] };
        let activity = &person["activity"];
        let (Some(uri), Some(track), Some(at)) = (person["uri"].as_str(), activity["entityUri"].as_str(), activity["timestamp"].as_str()) else { continue };
        if uri == me || !(track.starts_with("spotify:track:") || track.starts_with("spotify:episode:")) {
            continue;
        }
        // As horas vêm todas no mesmo formato, então a ordem do texto é a ordem do tempo.
        if latest.get(uri).is_none_or(|(known, _)| at > *known) {
            latest.insert(uri, (at, activity));
        }
    }
    let mut entries: Vec<_> = latest.into_iter().collect();
    let playing = |activity: &Value| activity["isPlaying"].as_bool().unwrap_or(false);
    entries.sort_by(|(_, (at, a)), (_, (bt, b))| (playing(b), bt).cmp(&(playing(a), at)));
    entries
        .into_iter()
        .map(|(uri, (at, activity))| json!({ "user": { "uri": uri }, "item": { "uri": activity["entityUri"] }, "playing": playing(activity), "at": at }))
        .collect()
}

async fn complete(session: &Session, known: &Known, mut entry: Value) -> Option<Value> {
    let user = entry["user"]["uri"].as_str()?.to_owned();
    let track = entry["item"]["uri"].as_str()?.to_owned();
    entry["user"] = match known.get(&user) {
        Some(person) => person,
        None => {
            let id = user.strip_prefix("spotify:user:")?;
            if id.contains(['/', '?', '#']) {
                return None;
            }
            let answer = session.spclient().get_user_profile(id, Some(0), Some(0)).await;
            let profile: Value = answer.ok().and_then(|bytes| serde_json::from_slice(&bytes).ok()).unwrap_or_default();
            let person = json!({ "uri": user, "name": profile["name"].as_str().unwrap_or(id), "image": profile["image_url"] });
            if profile["name"].is_string() {
                known.keep(&user, &person);
            }
            person
        }
    };
    entry["item"] = match known.get(&track) {
        Some(found) => found,
        None => {
            let found = item(&AudioItem::get_file(session, SpotifyUri::from_uri(&track).ok()?).await.ok()?);
            known.keep(&track, &found);
            found
        }
    };
    Some(entry)
}

async fn buddy_list(session: &Session) -> Result<Vec<Value>, Error> {
    let answer = session.spclient().request_as_json(&http::Method::GET, BUDDY_LIST, None, None).await?;
    Ok(sort_buddies(&serde_json::from_slice(&answer)?))
}

fn sort_buddies(answer: &Value) -> Vec<Value> {
    let mut friends: Vec<&Value> = answer["friends"].as_array().into_iter().flatten().filter(|f| f["track"]["uri"].is_string() && f["user"]["uri"].is_string()).collect();
    friends.sort_by_key(|f| std::cmp::Reverse(f["timestamp"].as_i64().unwrap_or(0)));
    let mut seen = HashSet::new();
    friends.retain(|f| seen.insert(f["user"]["uri"].as_str()));
    friends
        .into_iter()
        .take(MAX_FRIENDS)
        .map(|friend| {
            let (user, track) = (&friend["user"], &friend["track"]);
            json!({
                "user": { "uri": user["uri"], "name": user["name"], "image": user["imageUrl"] },
                "item": {
                    "uri": track["uri"],
                    "decorations": {
                        "identity": { "name": track["name"] },
                        "creators": track["artist"]["name"].as_str().map(named).into_iter().collect::<Vec<_>>(),
                        "parent": track["album"]["name"].as_str().map(named),
                        "visual_identity": { "cover": [{ "url": track["imageUrl"], "size": "large" }] },
                    },
                },
                "playing": false,
                "at": friend["timestamp"],
            })
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn feed_keeps_the_latest_of_each_friend_with_listeners_first() {
        let person = |uri: &str, track: &str, at: &str, playing: bool| json!({ "followEntity": { "uri": uri, "activity": { "entityUri": track, "timestamp": at, "isPlaying": playing } } });
        let answer = json!({ "entities": [
            person("spotify:user:ana", "spotify:track:1", "2026-12-30T10:00:00Z", false),
            person("spotify:user:ana", "spotify:track:2", "2026-12-30T12:00:00Z", false),
            person("spotify:user:beto", "spotify:track:3", "2026-12-30T09:00:00Z", true),
            person("spotify:user:eu", "spotify:track:4", "2026-12-30T13:00:00Z", true),
            { "artistEntity": { "uri": "spotify:artist:1" } },
        ] });
        let found: Vec<_> = sort_feed(&answer, "spotify:user:eu").iter().map(|e| e["item"]["uri"].as_str().unwrap().to_owned()).collect();
        assert_eq!(found, ["spotify:track:3", "spotify:track:2"]);
        assert!(sort_feed(&json!({}), "").is_empty());
    }

    #[test]
    fn following_leaves_artists_out() {
        let answer = json!({ "profiles": [
            { "uri": "spotify:user:ana", "name": "Ana", "image_url": "https://i/a" },
            { "uri": "spotify:artist:1", "name": "Cantor" },
        ] });
        let found = sort_following(&answer);
        assert_eq!(found.len(), 1);
        assert_eq!(found[0].1["image"], "https://i/a");
    }

    #[test]
    fn buddy_list_becomes_the_same_shape() {
        let answer = json!({ "friends": [
            { "timestamp": 1000, "user": { "uri": "spotify:user:ana", "name": "Ana" }, "track": { "uri": "spotify:track:1", "name": "Velha" } },
            { "timestamp": 2000, "user": { "uri": "spotify:user:ana", "name": "Ana", "imageUrl": "https://i/a" },
              "track": { "uri": "spotify:track:2", "name": "Nova", "artist": { "name": "Banda" } } },
        ] });
        let found = sort_buddies(&answer);
        assert_eq!(found.len(), 1);
        assert_eq!(found[0]["item"]["decorations"]["identity"]["name"], "Nova");
        assert_eq!(found[0]["user"]["image"], "https://i/a");
    }
}
