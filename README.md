# VoltzMusic

Player de música para Android, com três temas independentes e equalizador próprio. Em construção: já toca a biblioteca do aparelho, sem internet, e tem uma área do Spotify para contas Premium. Os temas são HyperOS, Nothing e Material 3 Expressive, em claro e escuro.

O plano completo está em [docs/arquitetura.md](docs/arquitetura.md). Os desenhos das telas estão em [mockups/](mockups/).

## Preparar

- Android Studio, com o Android SDK 37 instalado.
- Para o Spotify tocar no app, a ponte que roda o Soloist. Precisa do Python e do NDK 28.2.13676358, e baixa bibliotecas do Debian. Sem ela o app compila, mas o Soloist fica indisponível:

  ```powershell
  python platform/spotify-android/nativo/preparar.py "$env:LOCALAPPDATA/Android/Sdk/ndk/28.2.13676358"
  ```

- Para a segunda opção, o librespot, também o Rust. Ele imita o protocolo do Spotify sem autorização, o que contraria os termos e pode custar a conta. Contas novas costumam não tocar com ele:

  ```powershell
  rustup target add aarch64-linux-android x86_64-linux-android
  python platform/spotify-android/nativo/compilar_librespot.py "$env:LOCALAPPDATA/Android/Sdk/ndk/28.2.13676358"
  ```

- Um arquivo `local.properties` com o caminho do SDK. O Android Studio cria ao abrir o projeto.

## Comandos

No PowerShell, na pasta do projeto:

| Comando | O que faz |
|---|---|
| `.\dev testar` | Roda todos os testes automáticos |
| `.\dev compilar` | Gera o APK de teste |
| `.\dev instalar` | Instala no celular conectado |

O `dev` usa o Java que vem com o Android Studio. O APK fica em `app-android/build/outputs/apk/debug/`.

## Módulos

| Módulo | Conteúdo |
|---|---|
| `app-android` | Aplicativo do celular |
| `core/domain` | Modelos e contratos, sem Android |
| `core/data` | Banco de dados |
| `core/dsp` | Processamento de áudio, sem Android |
| `platform/audio-android` | Reprodução com Media3, em segundo plano |
| `platform/library-android` | Leitura das músicas do aparelho |
| `platform/spotify-android` | Login, API oficial e os dois motores: Soloist e librespot |
| `design-system` | Temas e componentes |
| `features` | Telas |

## Spotify

Cada pessoa usa a própria conta Premium, o próprio Client ID e a própria chave do Soloist. O app pede os três, guarda só no aparelho e baixa o Soloist direto do Spotify. Nada disso faz parte deste repositório.

## Licença

[Apache 2.0](LICENSE). As fontes em `design-system` são Figtree, Space Grotesk, Space Mono, Doto e Google Sans Flex, sob a SIL Open Font License, com os textos em `composeResources/files`. Os ícones são do Material Symbols, sob Apache 2.0.
