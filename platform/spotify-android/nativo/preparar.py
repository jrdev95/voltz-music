"""Prepara a ponte do Soloist: baixa a glibc oficial do Debian, confere, adapta e compila.

Uso: python preparar.py <pasta do NDK>
O Soloist não é baixado nem incluído aqui: o app o busca no endereço oficial do Spotify.
"""
import hashlib, io, os, posixpath, shutil, struct, subprocess, sys, tarfile, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
WORK = os.path.join(HERE, "..", "gerado")
MIRROR = "https://deb.debian.org/debian/"
PACKAGES = {'amd64': [('pool/main/g/gcc-14/libatomic1_14.2.0-19_amd64.deb', '212b399aae2f7299203d261a57e49372e09565a9a5ea971905f94a3960366c05'),
           ('pool/main/g/gcc-14/libgcc-s1_14.2.0-19_amd64.deb', '3c71917b490d1a17aed43196a2787a256ecf060526cdb20216a74bedc061b150'),
           ('pool/main/g/glibc/libc6_2.41-12+deb13u5_amd64.deb', 'b59b0625cd1a791375d40dab23a4d5d3d0641e3d0a773501becdc3725b7f99cf'),
           ('pool/main/g/glibc/libc6-dev_2.41-12+deb13u5_amd64.deb', '858f4d477cc39324f3c6582cdebcf38928fb385bb17b40518c77a7dccd296428')],
 'arm64': [('pool/main/g/gcc-14/libatomic1_14.2.0-19_arm64.deb', '7ccff90234484bf21ae5ecb79d25b6a84b2f4038f65dd139085b2e3a937cd8dc'),
           ('pool/main/g/gcc-14/libgcc-s1_14.2.0-19_arm64.deb', '1108bc87879833d6d9a145f22a4a15cddb34e065b4b5f4b97bee586adbac2851'),
           ('pool/main/g/glibc/libc6_2.41-12+deb13u5_arm64.deb', '0966fc3da1a26cc57647c68b5736f791b6e7eb498173a7993f63b6c89b4ed4f5'),
           ('pool/main/g/glibc/libc6-dev_2.41-12+deb13u5_arm64.deb', 'ff13ef61799ef4a9526a9e9568a8b91311f25f4211ea2ab1dd63028c000b0451')],
 'comum': [('pool/main/p/pulseaudio/libpulse-dev_17.0+dfsg1-2+b1_arm64.deb', '6c6f69b2e021e82fb51bf8000d1ac8799a2511e81f39a93d8f6b43fb90ec4d0f'),
           ('pool/main/l/linux/linux-libc-dev_6.12.117-1_all.deb', '8b4848725a2705e5b1612f2135c44300716690ba762368ab87df127e9a5ed416')]}
ABIS = {
    "arm64-v8a": ("arm64", "aarch64-linux-gnu", "ld-linux-aarch64.so.1"),
    "x86_64": ("amd64", "x86_64-linux-gnu", "ld-linux-x86-64.so.2"),
}


def fetch(path, digest):
    target = os.path.join(WORK, "pacotes", posixpath.basename(path))
    os.makedirs(os.path.dirname(target), exist_ok=True)
    if not os.path.exists(target):
        with urllib.request.urlopen(MIRROR + path, timeout=60) as r, open(target, "wb") as f:
            shutil.copyfileobj(r, f)
    data = open(target, "rb").read()
    if hashlib.sha256(data).hexdigest() != digest:
        sys.exit(f"Conferência falhou: {path}")
    return data


def unpack(deb, wanted, root):
    at = 8
    while at < len(deb):
        name, size = deb[at:at + 16].decode().strip().rstrip("/"), int(deb[at + 48:at + 58])
        if name.startswith("data.tar"):
            with tarfile.open(fileobj=io.BytesIO(deb[at + 60:at + 60 + size])) as tar:
                members = {posixpath.normpath(m.name): m for m in tar}
                for path, member in members.items():
                    if not wanted(path):
                        continue
                    for _ in range(8):
                        if not (member and (member.issym() or member.islnk())):
                            break
                        link = member.linkname
                        base = "" if member.islnk() else posixpath.dirname(posixpath.normpath(member.name))
                        member = members.get(posixpath.normpath(posixpath.join(base, link)).lstrip("/"))
                    if member and member.isfile():
                        out = os.path.join(root, *path.split("/"))
                        os.makedirs(os.path.dirname(out), exist_ok=True)
                        with open(out, "wb") as f:
                            f.write(tar.extractfile(member).read())
        at += 60 + size + (size & 1)


def adapt(path, abi):
    """Troca as chamadas que o Android bloqueia por uma resposta 'não existe', prevista pela glibc.

    Elas rodam antes de qualquer tratador de sinal, ou com sinais bloqueados, e por isso
    precisam ser resolvidas no próprio arquivo.
    """
    data, changes = bytearray(open(path, "rb").read()), 0
    if abi == "arm64-v8a":
        for number in (435, 99, 293):  # clone3, set_robust_list, rseq
            move, at = struct.pack("<I", 0xD2800008 | number << 5), -1
            while (at := data.find(move, at + 1)) >= 0:
                if at % 4:
                    continue
                call = next(p for p in range(at + 4, at + 48, 4) if data[p:p + 4] == b"\x01\x00\x00\xd4")
                data[call:call + 4] = struct.pack("<I", 0x928004A0)  # mov x0, #-ENOSYS
                changes += 1
    else:
        numbers = [435, 334]  # clone3, rseq
        if "libc.so" not in path:
            numbers.append(21)  # access: antiga, só existe no x86_64 do emulador
        for number in numbers:
            old = b"\xb8" + struct.pack("<I", number) + b"\x0f\x05"
            changes += data.count(old)
            data = data.replace(old, b"\x48\xc7\xc0" + struct.pack("<i", -38))
        move, at = b"\xb8" + struct.pack("<I", 273), -1  # set_robust_list
        while (at := data.find(move, at + 1)) >= 0:
            call = data.index(b"\x0f\x05", at + 5, at + 32)
            data[call:call + 2] = b"\x31\xc0"  # xor eax, eax
            changes += 1
    open(path, "wb").write(data)
    return changes


def main(ndk):
    bin_dir = os.path.join(ndk, "toolchains", "llvm", "prebuilt", "windows-x86_64" if os.name == "nt" else "linux-x86_64", "bin")
    for abi, (arch, triple, loader) in ABIS.items():
        root = os.path.join(WORK, "raiz", abi)
        lib = f"usr/lib/{triple}"
        for path, digest in PACKAGES[arch] + PACKAGES["comum"]:
            unpack(fetch(path, digest), lambda p: p.startswith(("usr/include", lib + "/")) and "gconv" not in p, root)
        assets = os.path.join(WORK, "assets", "ponte", abi)
        jni = os.path.join(WORK, "jniLibs", abi)
        os.makedirs(assets, exist_ok=True)
        os.makedirs(jni, exist_ok=True)
        # Só o carregador precisa ser executável; o Android só permite isso na pasta de bibliotecas do app.
        shutil.copy(os.path.join(root, lib, loader), os.path.join(jni, "libcarregador.so"))
        shutil.copy(os.path.join(root, lib, loader), os.path.join(assets, loader))
        for name in ("libc.so.6", "libm.so.6", "libpthread.so.0", "libdl.so.2", "librt.so.1", "libgcc_s.so.1", "libatomic.so.1"):
            shutil.copy(os.path.join(root, lib, name), os.path.join(assets, name))
        total = sum(adapt(p, abi) for p in (os.path.join(jni, "libcarregador.so"), os.path.join(assets, loader), os.path.join(assets, "libc.so.6")))
        for name, sources in (("libcompat.so", ["compat.c"]), ("libpulse.so.0", ["pulse.c"])):
            subprocess.run([
                os.path.join(bin_dir, "clang"), f"--target={triple}", "-shared", "-fPIC", "-O2", "-Wall", "-Wextra",
                "-Wno-unused-command-line-argument", "-fno-stack-protector", "-nostdlib", "-fuse-ld=lld",
                "-nostdlibinc", f"-isystem{root}/usr/include", f"-isystem{root}/usr/include/{triple}",
                f"-Wl,-soname,{name}", "-Wl,-z,max-page-size=16384", "-o", os.path.join(assets, name),
                *(os.path.join(HERE, s) for s in sources),
                *([os.path.join(assets, "libcompat.so")] if name != "libcompat.so" else []),
                os.path.join(assets, "libc.so.6"),
            ], check=True)
        # Programa de prova da ponte: vai só para o teste automático, nunca para o app.
        test_assets = os.path.join(WORK, "androidTest", "prova", abi)
        os.makedirs(test_assets, exist_ok=True)
        crt = os.path.join(root, lib)
        subprocess.run([
            os.path.join(bin_dir, "clang"), f"--target={triple}", "-pie", "-fPIE", "-O2", "-Wall", "-Wextra",
            "-fno-stack-protector", "-nostdlib", "-fuse-ld=lld", "-nostdlibinc",
            f"-isystem{root}/usr/include", f"-isystem{root}/usr/include/{triple}",
            f"-Wl,-dynamic-linker,/lib/{loader}", "-Wl,-z,max-page-size=16384", "-o", os.path.join(test_assets, "prova"),
            f"{crt}/Scrt1.o", f"{crt}/crti.o", os.path.join(HERE, "prova.c"),
            os.path.join(assets, "libc.so.6"), os.path.join(assets, "libm.so.6"), f"{crt}/crtn.o",
        ], check=True)
        print(abi, "pronto;", total, "chamadas adaptadas")


main(sys.argv[1])
