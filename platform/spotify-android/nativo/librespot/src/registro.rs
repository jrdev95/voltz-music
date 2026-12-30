//! O registro vai para a saída de erros, que o app mostra no diagnóstico.

use std::sync::OnceLock;
use tokio::sync::mpsc::UnboundedSender;

static REFUSED: OnceLock<UnboundedSender<()>> = OnceLock::new();
struct Printer;

/// Só avisos e erros: as linhas comuns do librespot trazem o nome da conta e o que a pessoa ouve.
impl log::Log for Printer {
    fn enabled(&self, metadata: &log::Metadata) -> bool {
        metadata.level() <= log::Level::Warn || metadata.target().starts_with("voltz_librespot")
    }

    fn log(&self, record: &log::Record) {
        if !self.enabled(record.metadata()) {
            return;
        }
        let text = record.args().to_string();
        // O librespot não tem outro sinal para isto: ele segue sem a chave e pula música por música.
        if record.target() == "librespot_core::audio_key" && text.starts_with("error audio key") {
            if let Some(refused) = REFUSED.get() {
                let _ = refused.send(());
            }
        }
        eprintln!("{}: {text}", record.target());
    }

    fn flush(&self) {}
}

/// `refused` recebe um aviso a cada chave de áudio que o Spotify nega.
pub fn start(refused: UnboundedSender<()>) {
    let _ = REFUSED.set(refused);
    if log::set_logger(&Printer).is_ok() {
        log::set_max_level(log::LevelFilter::Info);
    }
}
