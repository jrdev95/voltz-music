# VoltzMusic

Player de música para Android, com três temas independentes e equalizador próprio. Em construção: já toca a biblioteca do aparelho, sem internet, ainda sem o visual final.

O plano completo está em [docs/arquitetura.md](docs/arquitetura.md). Os desenhos das telas estão em [mockups/](mockups/).

## Preparar

- Android Studio, com o Android SDK 37 instalado.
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
| `design-system` | Temas e componentes |
| `features` | Telas |
| `lab-soloist` | Experimento com o Spotify, [à parte do player](lab-soloist/README.md) |

`providers` entra na etapa que o usa.

## Licença

[Apache 2.0](LICENSE)
