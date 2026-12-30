"""Compila o motor librespot para os celulares e o emulador.

Uso: python compilar_librespot.py <pasta do NDK> [abi]
Precisa do Rust com os alvos aarch64-linux-android e x86_64-linux-android.
"""
import glob, os, shutil, subprocess, sys

HERE = os.path.dirname(os.path.abspath(__file__))
PROJECT = os.path.join(HERE, "librespot")
OUT = os.path.join(HERE, "..", "gerado")
API = "29"
ABIS = {"arm64-v8a": "aarch64-linux-android", "x86_64": "x86_64-linux-android"}

SOURCE = os.path.join(OUT, "librespot")
REPOSITORY = "https://github.com/librespot-org/librespot"
REVISION = "15e02e86c72d96dd39d548e3749f00abe39ffdde"


def prepare():
    """Baixa o librespot na versão certa e muda uma linha: ele se apresenta como o Spotify de computador.

    O login usa o identificador do Spotify de computador, o único que aceita voltar para este aparelho. O Spotify
    recusa esse identificador vindo de um programa que diz rodar no Android.
    """
    mark = os.path.join(SOURCE, "pronto")
    if os.path.exists(mark) and open(mark).read() == REVISION:
        return
    os.makedirs(SOURCE, exist_ok=True)
    git = lambda *words: subprocess.run(["git", "-C", SOURCE, *words], check=True)
    git("init", "--quiet")
    git("fetch", "--quiet", "--depth", "1", REPOSITORY, REVISION)
    git("checkout", "--quiet", "--force", "FETCH_HEAD")
    config = os.path.join(SOURCE, "core", "src", "config.rs")
    text = open(config, encoding="utf-8").read()
    original = "pub const OS: &str = std::env::consts::OS;"
    assert text.count(original) == 1, "o librespot mudou: confira a linha do sistema em core/src/config.rs"
    open(config, "w", encoding="utf-8", newline="\n").write(text.replace(original, 'pub const OS: &str = "linux";'))
    open(mark, "w").write(REVISION)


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
