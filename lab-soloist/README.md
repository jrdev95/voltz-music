# Prova do Soloist

Experimento da etapa 1: rodar o [Soloist](https://developer.spotify.com/personal/documentation/soloist), player oficial do Spotify para Linux, dentro de um app Android. Não faz parte do player.

## Como funciona

O Soloist não é alterado nem distribuído aqui. O app baixa o programa do endereço oficial quando a pessoa pede, e cada uma usa a própria chave.

| Peça | Função |
|---|---|
| `libcarregador.so` | Carregador da glibc. É o único arquivo executado, na pasta de bibliotecas do app, como o Android exige |
| glibc do Debian | Bibliotecas que o programa Linux espera. Cinco chamadas que o Android bloqueia respondem "não existe" |
| `libcompat.so` | Trata chamadas bloqueadas e repassa ao app as perguntas de rede (DNS e interfaces) |
| `libpulse.so.0` | Recebe o som do Soloist e o entrega ao app, que toca com `AudioTrack` |

O controle usa a API WebSocket oficial, só dentro do aparelho.

## Compilar

Precisa de Python 3 e do NDK 28.2.

```powershell
python lab-soloist/nativo/preparar.py "$env:LOCALAPPDATA/Android/Sdk/ndk/28.2.13676358"
```

```powershell
.\dev :lab-soloist:assembleDebug
```

## Antes de distribuir

- A glibc é LGPL 2.1 e está modificada: a distribuição exige os avisos, a licença e o código correspondente.
- Confirmar com o Spotify se este uso no Android é aceito; a documentação lista só Linux, Mac e Windows.
- Cada versão do Soloist vence 90 dias depois de publicada e precisa ser baixada de novo.
