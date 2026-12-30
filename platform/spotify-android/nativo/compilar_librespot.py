"""Compila o motor librespot para os celulares e o emulador.

Uso: python compilar_librespot.py <pasta do NDK> [abi]
Precisa do Rust com os alvos aarch64-linux-android e x86_64-linux-android.
"""
import glob, hashlib, os, shutil, subprocess, sys

HERE = os.path.dirname(os.path.abspath(__file__))
PROJECT = os.path.join(HERE, "librespot")
OUT = os.path.join(HERE, "..", "gerado")
API = "29"
ABIS = {"arm64-v8a": "aarch64-linux-android", "x86_64": "x86_64-linux-android"}

SOURCE = os.path.join(OUT, "librespot")
REPOSITORY = "https://github.com/librespot-org/librespot"
REVISION = "15e02e86c72d96dd39d548e3749f00abe39ffdde"

# Arquivo, trecho original e o que entra no lugar.
CHANGES = [
    # O login usa o identificador do Spotify de computador, o único que aceita voltar para este aparelho. O Spotify
    # recusa esse identificador vindo de um programa que diz rodar no Android.
    ("core/src/config.rs", "pub const OS: &str = std::env::consts::OS;", 'pub const OS: &str = "linux";'),
    # Ao abrir uma lista ou receber a música de outro aparelho, ele não conta se ficou no aleatório ou repetindo.
    ("connect/src/spirc.rs", """        if self.connect_state.current_track(MessageField::is_some) {
            self.load_track(cmd_options.start_playing, cmd_options.seek_to)?;""", """        self.tell_options();
        if self.connect_state.current_track(MessageField::is_some) {
            self.load_track(cmd_options.start_playing, cmd_options.seek_to)?;"""),
    ("connect/src/spirc.rs", """        self.load_track(is_playing, position.try_into()?)
    }
""", """        self.tell_options();
        self.load_track(is_playing, position.try_into()?)
    }

    fn tell_options(&self) {
        self.player.emit_shuffle_changed_event(self.connect_state.shuffling_context());
        self.player.emit_repeat_changed_event(self.connect_state.repeat_context(), self.connect_state.repeat_track());
    }
"""),
    # Ele só conta a fila ao abrir uma lista. Assim conta também ao trocar a ordem e ao mudar de música, antes de avisar o
    # Spotify, que demora a responder.
    ("connect/src/spirc.rs", """    async fn notify(&mut self) -> Result<(), Error> {
""", """    async fn notify(&mut self) -> Result<(), Error> {
        self.emit_set_queue_event();
"""),
    # Pular com "repetir uma" ligado passa a repetir a próxima, como no player das músicas do aparelho.
    ("connect/src/state/tracks.rs", """        // when we skip in repeat track, we don't repeat the current track anymore
        if self.repeat_track() {
            self.set_repeat_track(false);
        }

""", ""),
]
VERSION = REVISION + " " + hashlib.sha256(repr(CHANGES).encode()).hexdigest()[:12]


def prepare():
    """Baixa o librespot na versão certa e faz nele as mudanças de CHANGES."""
    mark = os.path.join(SOURCE, "pronto")
    if os.path.exists(mark) and open(mark).read() == VERSION:
        return
    os.makedirs(SOURCE, exist_ok=True)
    git = lambda *words: subprocess.run(["git", "-C", SOURCE, *words], check=True)
    git("init", "--quiet")
    git("fetch", "--quiet", "--depth", "1", REPOSITORY, REVISION)
    git("checkout", "--quiet", "--force", "FETCH_HEAD")
    for name, original, changed in CHANGES:
        path = os.path.join(SOURCE, *name.split("/"))
        text = open(path, encoding="utf-8").read()
        assert text.count(original) == 1, f"o librespot mudou: confira {name}"
        open(path, "w", encoding="utf-8", newline="\n").write(text.replace(original, changed))
    open(mark, "w").write(VERSION)


prepare()
ndk = sys.argv[1]
tools = glob.glob(os.path.join(ndk, "toolchains", "llvm", "prebuilt", "*", "bin"))[0]
exe = ".exe" if os.name == "nt" else ""
script = ".cmd" if os.name == "nt" else ""

for abi, target in ABIS.items():
    if len(sys.argv) > 2 and abi != sys.argv[2]:
        continue
    clang = os.path.join(tools, f"{target}{API}-clang{script}")
    under = target.replace("-", "_")
    env = dict(os.environ)
    env[f"CC_{under}"] = clang
    env[f"AR_{under}"] = os.path.join(tools, f"llvm-ar{exe}")
    env[f"CARGO_TARGET_{under.upper()}_LINKER"] = clang
    # O Android recente pode usar páginas de memória de 16 KB. Os caminhos deste computador não vão no programa.
    home = os.environ.get("CARGO_HOME") or os.path.join(os.path.expanduser("~"), ".cargo")
    flags = ["-C", "link-arg=-Wl,-z,max-page-size=16384", f"--remap-path-prefix={home}=cargo", f"--remap-path-prefix={PROJECT}=voltz", f"--remap-path-prefix={os.path.realpath(SOURCE)}=librespot"]
    env.pop("RUSTFLAGS", None)
    env["CARGO_ENCODED_RUSTFLAGS"] = "\x1f".join(flags)
    subprocess.run(["cargo", "build", "--release", "--locked", "--target", target], cwd=PROJECT, env=env, check=True)
    # O Android só deixa executar arquivos que vieram no app com nome de biblioteca. A prova vai só no app de testes.
    for name, folder, library in (("voltz-librespot", "jniLibs", "liblibrespot.so"), ("prova", "androidTestLibs", "libprovasom.so")):
        target_file = os.path.join(OUT, folder, abi, library)
        os.makedirs(os.path.dirname(target_file), exist_ok=True)
        shutil.copyfile(os.path.join(PROJECT, "target", target, "release", name), target_file)
        print(f"{abi} {library}: {os.path.getsize(target_file) // 1024} KB")
