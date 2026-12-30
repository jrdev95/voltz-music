//! Eventos no mesmo formato do Soloist, para o app não precisar saber qual dos dois está tocando.

use std::time::{SystemTime, UNIX_EPOCH};

use librespot_metadata::audio::{AudioItem, UniqueFields};
use serde_json::{Value, json};

pub fn emit(event: Value) {
    println!("{event}");
}

pub fn position(position_ms: u32, playing: bool) -> Value {
    let now = SystemTime::now().duration_since(UNIX_EPOCH).map_or(0, |d| d.as_millis() as u64);
    json!({ "position_ms": position_ms, "timestamp_ms": now, "speed": if playing { 1 } else { 0 } })
}

/// Artista ou álbum, só com o nome.
pub fn named(name: &str) -> Value {
    json!({ "entity": { "decorations": { "identity": { "name": name } } } })
}

pub fn item(track: &AudioItem) -> Value {
    let (artists, album): (Vec<String>, Option<String>) = match &track.unique_fields {
        UniqueFields::Track { artists, album, .. } => (artists.iter().map(|a| a.name.clone()).collect(), Some(album.clone())),
        UniqueFields::Local { artists, album, .. } => (artists.iter().cloned().collect(), album.clone()),
        UniqueFields::Episode { show_name, .. } => (vec![show_name.clone()], None),
    };
    let covers: Vec<Value> = track
        .covers
        .iter()
        .map(|c| json!({ "url": c.url, "size": if c.width >= 600 { "large" } else if c.width >= 200 { "default" } else { "small" } }))
        .collect();
    json!({
        "uri": track.uri,
        "decorations": {
            "identity": { "name": track.name },
            "creators": artists.iter().map(|a| named(a)).collect::<Vec<_>>(),
            "parent": album.as_deref().map(named),
            "visual_identity": { "cover": covers },
            "playback": { "duration_ms": track.duration_ms },
        },
    })
}
