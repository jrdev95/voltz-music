//! Liga o librespot ao VoltzMusic. Pedidos chegam pela entrada e eventos saem pela saída, um JSON por linha.
//! A primeira linha é a configuração. As credenciais só passam por aqui: quem as guarda, cifradas, é o app.

mod amigos;
mod avisos;
mod registro;
mod som;

use std::sync::Arc;
use std::sync::atomic::Ordering;
use std::time::Duration;

use avisos::{emit, item, position};
use futures_util::StreamExt;
use librespot_connect::{ConnectConfig, LoadContextOptions, LoadRequest, LoadRequestOptions, Options, PlayingTrack, Spirc};
use librespot_core::authentication::Credentials;
use librespot_core::cache::Cache;
use librespot_core::config::{DeviceType, SessionConfig};
use librespot_core::error::ErrorKind;
use librespot_core::{Error, Session, SpotifyUri};
use librespot_discovery::Discovery;
use librespot_playback::config::{Bitrate, PlayerConfig, VolumeCtrl};
use librespot_playback::mixer::{Mixer, MixerConfig, softmixer::SoftMixer};
use librespot_playback::player::{Player, PlayerEvent};
use log::{info, warn};
use serde_json::{Value, json};
use som::{BridgeSink, Signals};
use tokio::io::{AsyncBufReadExt, BufReader, Lines, Stdin};

/// Músicas seguidas que não abrem antes de desistir, em vez de pular a lista inteira.
const MAX_FAILURES: u32 = 3;
const MAX_ATTEMPTS: u32 = 6;
/// A partir daqui a conexão deu certo de verdade.
const STABLE: Duration = Duration::from_secs(30);

/// O Android responde "localhost", e com esse nome o app do Spotify procuraria em si mesmo.
#[unsafe(no_mangle)]
pub extern "C" fn gethostname(name: *mut libc::c_char, size: libc::size_t) -> libc::c_int {
    let text = format!("voltzmusic-{}\0", std::process::id());
    if name.is_null() || size < text.len() {
        return -1;
    }
    // Cabe, como conferido acima.
    unsafe { std::ptr::copy_nonoverlapping(text.as_ptr().cast(), name, text.len()) };
    0
}

/// O que está tocando, para retomar do mesmo ponto se a conexão cair.
#[derive(Default)]
struct Now {
    active: bool,
    playing: bool,
    track: Option<String>,
    context: Option<String>,
    uris: Vec<String>,
    position_ms: u32,
    since: Option<std::time::Instant>,
    shuffle: bool,
    repeat: bool,
    repeat_track: bool,
    /// Já tocou alguma coisa nesta sessão: uma chave negada é então um caso isolado.
    proven: bool,
    failures: u32,
}

impl Now {
    fn at(&self) -> u32 {
        self.position_ms + self.since.map_or(0, |s| s.elapsed().as_millis() as u32)
    }

    fn mark(&mut self, position_ms: u32, playing: bool) {
        self.position_ms = position_ms;
        self.playing = playing;
        self.since = playing.then(std::time::Instant::now);
    }

    fn options(&self, start: bool, seek_to: u32, track: Option<String>) -> LoadRequestOptions {
        LoadRequestOptions {
            start_playing: start,
            seek_to,
            context_options: Some(LoadContextOptions::Options(Options {
                shuffle: self.shuffle,
                repeat: self.repeat,
                repeat_track: self.repeat_track,
            })),
            playing_track: track.map(PlayingTrack::Uri),
        }
    }

    fn resume(&self, start: bool) -> Option<LoadRequest> {
        let track = self.track.clone()?;
        let options = self.options(start, self.at(), Some(track.clone()));
        Some(match &self.context {
            Some(context) => LoadRequest::from_context_uri(context.clone(), options),
            None if self.uris.contains(&track) => LoadRequest::from_tracks(self.uris.clone(), options),
            None => LoadRequest::from_tracks(vec![track], options),
        })
    }
}

type Input = Lines<BufReader<Stdin>>;

#[tokio::main(worker_threads = 2)]
async fn main() {
    run().await;
    // Desmontar tudo aos poucos faz o aviso na rede falhar no caminho, e o Android registraria um defeito.
    std::process::exit(0);
}

async fn run() {
    let (refused_out, mut refused) = tokio::sync::mpsc::unbounded_channel();
    registro::start(refused_out);
    let mut input = BufReader::new(tokio::io::stdin()).lines();
    let Some(setup) = read(&mut input).await else { return };
    let text = |name: &str| setup[name].as_str().unwrap_or_default().to_owned();
    let (name, device_id, socket) = (text("name"), text("device_id"), text("audio_socket"));
    let mut known = known_login(&setup);

    // O identificador padrão é o do Spotify de computador, o mesmo do login. Ver compilar_librespot.py.
    let config = SessionConfig { device_id: device_id.clone(), autoplay: Some(true), tmp_dir: text("temp").into(), ..Default::default() };
    let cache = match Cache::new(None::<&str>, None, None, None) {
        Ok(cache) => cache.with_memory_credentials(),
        Err(e) => return warn!("sem memória para a sessão: {e}"),
    };
    let mixer = match SoftMixer::open(MixerConfig { volume_ctrl: VolumeCtrl::Linear, ..Default::default() }) {
        Ok(mixer) => Arc::new(mixer),
        Err(e) => return warn!("sem controle de volume: {e}"),
    };
    let signals = Arc::new(Signals::default());
    let mut session = Session::new(config.clone(), Some(cache.clone()));
    let player = Player::new(
        PlayerConfig { bitrate: Bitrate::Bitrate320, ..Default::default() },
        session.clone(),
        mixer.get_soft_volume(),
        {
            let signals = signals.clone();
            move || Box::new(BridgeSink::new(socket, signals))
        },
    );
    let mut events = player.get_player_event_channel();
    let mut now = Now::default();
    let mut attempts = 0;
    // Pedidos que chegaram enquanto não havia conexão.
    let mut waiting: Vec<Value> = Vec::new();
    let friends = amigos::Known::default();

    loop {
        let login = match known.take() {
            Some(login) => login,
            None => {
                emit(json!({ "type": "auth_state", "logged_in": false }));
                match pair(&name, &device_id, &config.client_id, &mut input, &mut waiting).await {
                    Some(chosen) => chosen,
                    None => return,
                }
            }
        };
        session = Session::new(config.clone(), Some(cache.clone()));
        player.set_session(session.clone());
        let connect = ConnectConfig {
            name: name.clone(),
            device_type: DeviceType::Smartphone,
            initial_volume: u16::MAX,
            emit_set_queue_events: true,
            ..Default::default()
        };
        let started = tokio::select! {
            started = Spirc::new(connect, session.clone(), login.clone(), player.clone(), mixer.clone()) => started,
            _ = keep(&mut input, &mut waiting) => return,
        };
        let (spirc, task) = match started {
            Ok(ready) => ready,
            Err(e) => {
                warn!("não entrou no Spotify: {e}");
                if denied(&e) {
                    return emit(json!({ "type": "credentials_refused", "premium": e.to_string().contains("Premium") }));
                }
                attempts += 1;
                if attempts >= MAX_ATTEMPTS {
                    return;
                }
                tokio::select! {
                    _ = tokio::time::sleep(Duration::from_secs(1 << attempts)) => {}
                    _ = keep(&mut input, &mut waiting) => return,
                }
                known = Some(login);
                continue;
            }
        };
        let since = std::time::Instant::now();
        let reusable = cache.credentials().unwrap_or(login);
        match serde_json::to_value(&reusable) {
            Ok(value) => emit(json!({ "type": "credentials", "value": value })),
            Err(e) => warn!("credenciais sem formato: {e}"),
        }
        emit(json!({ "type": "auth_state", "logged_in": true }));

        // A conexão caiu no meio: volta de onde estava.
        if std::mem::take(&mut now.active) {
            for command in &waiting {
                match command["command"].as_str() {
                    Some("play") => now.playing = true,
                    Some("pause") => now.playing = false,
                    _ => {}
                }
            }
            if let Some(request) = now.resume(now.playing) {
                done(spirc.activate().and_then(|_| spirc.load(request)));
                waiting.retain(|c| !matches!(c["command"].as_str(), Some("play" | "pause")));
            }
        }
        for command in waiting.drain(..) {
            done(obey(&command, &spirc, &session, &friends, &mut now, &signals));
        }

        tokio::pin!(task);
        loop {
            tokio::select! {
                _ = &mut task => break,
                line = read(&mut input) => match line {
                    Some(command) => done(obey(&command, &spirc, &session, &friends, &mut now, &signals)),
                    None => {
                        let _ = spirc.shutdown();
                        // Avisa ao Spotify que este aparelho saiu, sem esperar demais.
                        let _ = tokio::time::timeout(Duration::from_secs(2), &mut task).await;
                        return;
                    }
                },
                Some(event) = events.recv() => tell(event, &spirc, &session, &mut now),
                Some(_) = refused.recv() => if !now.proven && now.active {
                    now.active = false;
                    done(spirc.disconnect(true));
                    emit(json!({ "type": "playback_failed", "reason": "key" }));
                },
            }
        }
        info!("a conexão com o Spotify caiu");
        // Uma conexão que cai logo ao abrir não pode virar uma sequência de logins sem fim.
        attempts = if since.elapsed() > STABLE { 0 } else { attempts + 1 };
        if attempts >= MAX_ATTEMPTS {
            return;
        }
        tokio::select! {
            _ = tokio::time::sleep(Duration::from_secs(1 << attempts)) => {}
            _ = keep(&mut input, &mut waiting) => return,
        }
        known = Some(reusable);
    }
}

/// O que o app mandou para entrar: o login guardado ou o do navegador. Nulo pede o pareamento pelo app do Spotify.
fn known_login(setup: &Value) -> Option<Credentials> {
    if let Ok(saved) = serde_json::from_value(setup["credentials"].clone()) {
        return Some(saved);
    }
    setup["access_token"].as_str().map(Credentials::with_access_token)
}

/// O Spotify entendeu e negou. Falhas de rede e servidores ocupados não contam.
fn denied(e: &Error) -> bool {
    let text = e.to_string();
    matches!(e.kind, ErrorKind::PermissionDenied | ErrorKind::Unauthenticated | ErrorKind::FailedPrecondition)
        && !text.contains("Try another access point")
        && !text.contains("Couldn't successfully authenticate")
}

/// Uma linha válida da entrada. Nulo quando o app a fecha, que é o pedido para encerrar.
async fn read(input: &mut Input) -> Option<Value> {
    loop {
        match serde_json::from_str(&input.next_line().await.ok()??) {
            Ok(value) => return Some(value),
            Err(_) => warn!("pedido fora do formato"),
        }
    }
}

/// Guarda os pedidos até o app encerrar.
async fn keep(input: &mut Input, waiting: &mut Vec<Value>) {
    while let Some(command) = read(input).await {
        waiting.push(command);
    }
}

/// Aparece na rede até a pessoa escolher este aparelho no app do Spotify.
async fn pair(name: &str, device_id: &str, client_id: &str, input: &mut Input, waiting: &mut Vec<Value>) -> Option<Credentials> {
    let mut discovery = match Discovery::builder(device_id, client_id).name(name.to_owned()).device_type(DeviceType::Smartphone).launch() {
        Ok(discovery) => discovery,
        Err(e) => {
            warn!("não apareceu na rede: {e}");
            return None;
        }
    };
    info!("visível na rede");
    loop {
        tokio::select! {
            event = discovery.next() => match event {
                Some(chosen) => {
                    discovery.shutdown().await;
                    return Some(chosen);
                }
                None => return None,
            },
            _ = keep(input, waiting) => return None,
        }
    }
}

fn done(result: Result<(), Error>) {
    if let Err(e) = result {
        warn!("pedido não atendido: {e}");
    }
}

fn obey(command: &Value, spirc: &Spirc, session: &Session, friends: &amigos::Known, now: &mut Now, signals: &Signals) -> Result<(), Error> {
    let enabled = command["enabled"].as_bool().unwrap_or_default();
    match command["command"].as_str().unwrap_or_default() {
        "load" => {
            let context = command["context_uri"].as_str().map(str::to_owned);
            now.uris = command["uris"].as_array().into_iter().flatten().filter_map(|u| u.as_str().map(str::to_owned)).collect();
            let start = command["offset"]["uri"].as_str().map(str::to_owned);
            // Sem ponto de partida, o aleatório sorteia a primeira. Em lista solta, a primeira é a escolhida.
            let start = start.or_else(|| now.uris.first().cloned());
            let options = now.options(true, command["position_ms"].as_u64().unwrap_or(0) as u32, start);
            let request = match &context {
                Some(uri) => LoadRequest::from_context_uri(uri.clone(), options),
                None if now.uris.is_empty() => return Ok(()),
                None => LoadRequest::from_tracks(now.uris.clone(), options),
            };
            now.context = context;
            now.playing = true;
            now.failures = 0;
            signals.discard.store(true, Ordering::Release);
            if !now.active {
                spirc.activate()?;
            }
            spirc.load(request)
        }
        "play" if now.active => {
            now.playing = true;
            spirc.play()
        }
        // Outro aparelho assumiu nesse meio-tempo.
        "play" => match now.resume(true) {
            Some(request) => spirc.activate().and_then(|_| spirc.load(request)),
            None => Ok(()),
        },
        "pause" => {
            now.playing = false;
            signals.paused.store(true, Ordering::Release);
            spirc.pause()
        }
        "skip_next" => {
            signals.discard.store(true, Ordering::Release);
            spirc.next()
        }
        "skip_prev" => {
            signals.discard.store(true, Ordering::Release);
            // O app já trata o "voltar ao começo", que o librespot faria sozinho depois de 3 segundos.
            if now.at() > 2_500 {
                spirc.set_position_ms(0)?;
            }
            spirc.prev()
        }
        "seek" => {
            signals.discard.store(true, Ordering::Release);
            spirc.set_position_ms(command["position_ms"].as_u64().unwrap_or(0) as u32)
        }
        // Fora de uso o librespot ignora estes três: valem para a próxima lista.
        "set_shuffle" => {
            now.shuffle = enabled;
            if now.active { spirc.shuffle(enabled) } else { Ok(()) }
        }
        "set_repeat_context" => {
            now.repeat = enabled;
            if now.active { spirc.repeat(enabled) } else { Ok(()) }
        }
        "set_repeat_track" => {
            now.repeat_track = enabled;
            if now.active { spirc.repeat_track(enabled) } else { Ok(()) }
        }
        "add_to_queue" => spirc.add_to_queue(SpotifyUri::from_uri(command["uri"].as_str().unwrap_or_default())?),
        "friends" => {
            amigos::answer(session.clone(), friends.clone());
            Ok(())
        }
        // O Soloist precisa destes; aqui o estado chega sozinho.
        "activate" | "get_state" | "get_queue" => Ok(()),
        other => {
            warn!("pedido desconhecido: {other}");
            Ok(())
        }
    }
}

fn tell(event: PlayerEvent, spirc: &Spirc, session: &Session, now: &mut Now) {
    let state = |status: &str, at: u32, moving: bool| emit(json!({ "type": "playback_state", "status": status, "position": position(at, moving) }));
    // A fila daqui vem sem os nomes das músicas: o app busca a lista completa na Web API.
    let stale = || emit(json!({ "type": "queue_stale" }));
    match event {
        PlayerEvent::SessionConnected { .. } => now.active = true,
        // Queda da rede: segue valendo o que tocava, para retomar.
        PlayerEvent::SessionDisconnected { .. } if session.is_invalid() => {}
        PlayerEvent::SessionDisconnected { .. } => {
            now.active = false;
            now.mark(now.at(), false);
            state("paused", now.at(), false);
        }
        PlayerEvent::TrackChanged { audio_item } => {
            now.track = Some(audio_item.uri.clone());
            emit(json!({ "type": "track_changed", "item": item(&audio_item) }));
            stale();
        }
        PlayerEvent::Loading { position_ms, .. } => {
            // Pular com a música pausada também passa por aqui.
            let playing = now.playing;
            now.mark(position_ms, false);
            now.playing = playing;
            state(if playing { "buffering" } else { "paused" }, position_ms, false);
        }
        PlayerEvent::Playing { position_ms, .. } => {
            now.proven = true;
            now.failures = 0;
            now.mark(position_ms, true);
            state("playing", position_ms, true);
        }
        PlayerEvent::Paused { position_ms, .. } => {
            now.mark(position_ms, false);
            state("paused", position_ms, false);
        }
        PlayerEvent::Stopped { .. } => {
            now.mark(now.at(), false);
            state("paused", now.at(), false);
        }
        PlayerEvent::Seeked { position_ms, .. } | PlayerEvent::PositionCorrection { position_ms, .. } => {
            now.mark(position_ms, now.playing);
            emit(json!({ "type": "position_sync", "position": position(position_ms, now.playing) }));
        }
        PlayerEvent::ShuffleChanged { shuffle } => {
            now.shuffle = shuffle;
            emit(json!({ "type": "options_changed", "options": { "shuffle": shuffle } }));
            stale();
        }
        PlayerEvent::RepeatChanged { context, track } => {
            now.repeat = context;
            now.repeat_track = track;
            let repeat = if track { "track" } else if context { "context" } else { "off" };
            emit(json!({ "type": "options_changed", "options": { "repeat": repeat } }));
            stale();
        }
        PlayerEvent::SetQueue { context_uri, .. } => {
            // Listas soltas ganham um endereço interno que não serve para tocar de novo.
            let kind = context_uri.split(':').nth(1).unwrap_or_default();
            now.context = matches!(kind, "album" | "playlist" | "artist" | "show" | "user" | "collection").then_some(context_uri);
            emit(json!({ "type": "context_changed", "context": { "uri": now.context } }));
            stale();
        }
        PlayerEvent::Unavailable { .. } => {
            now.failures += 1;
            if now.failures >= MAX_FAILURES && now.active {
                now.active = false;
                done(spirc.disconnect(true));
                emit(json!({ "type": "playback_failed", "reason": "unavailable" }));
            }
        }
        _ => {}
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn uses_the_saved_login_before_the_browser_one() {
        let login = serde_json::to_value(Credentials::with_access_token("guardado")).unwrap();
        let data = |setup: Value| known_login(&setup).map(|found| String::from_utf8(found.auth_data).unwrap());
        assert_eq!(data(json!({ "credentials": login, "access_token": "novo" })).unwrap(), "guardado");
        assert_eq!(data(json!({ "access_token": "novo" })).unwrap(), "novo");
        assert!(data(json!({})).is_none());
    }

    #[test]
    fn looks_like_the_desktop_app_everywhere() {
        assert_eq!(librespot_core::config::OS, "linux");
        assert_eq!(SessionConfig::default().client_id, "65b708073fc0480ea92a077233ca87bd");
    }
}
