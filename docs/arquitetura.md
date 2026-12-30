# Arquitetura e plano de etapas

Versão 3, 28/12/2026. **Aprovada pelo usuário.** Etapas 0 e 1 concluídas em 28/12/2026, com testes no S24 Ultra. Etapa 2 concluída em 28/12/2026 na versão 0.2.0, testada no emulador e confirmada pelo usuário no S24 Ultra. Pendente da etapa 1: medir a bateria com a tela apagada, que agora é contada sozinha durante o uso.

O que está marcado como **confirmado** foi conferido hoje na documentação ou no código-fonte oficial (links no fim). O que está marcado como **a testar** depende do aparelho e só será decidido com medição.

## 1. O que será construído

Um player de música para Android que toca a biblioteca do próprio aparelho, sem conta e sem internet. Quem tem Premium pode tocar também o Spotify, em uma área separada. Tem equalizador próprio, letras e três temas independentes: HyperOS (vidro), Nothing e Material 3 Expressive. Depois vêm o app para Galaxy Watch 7 e a versão para Windows e Linux.

| Item | Decisão |
|---|---|
| Android mínimo | 10 (API 29) |
| Aparelho de teste | Galaxy S24 Ultra, Android 17, sem DAC |
| Uso | Pessoal, código aberto |
| Privacidade | Sem telemetria. Nenhuma informação da biblioteca sai do aparelho sem você permitir |
| Visual | Mockups e transições em `mockups/` |

## 2. Decisões que dependem de você

### Spotify: tocar dentro do app com o Soloist
O **Soloist** é um player oficial do Spotify, sem interface própria, liberado para uso pessoal (confirmado). A proposta é: a API oficial cuida de busca, playlists e comandos, e o Soloist toca a música dentro do nosso app.

**O que é preciso**
- Conta Premium, um Client ID e uma chave do Soloist. **Cada pessoa cria a sua**, e nenhuma vai no código nem no app distribuído.
- O programa é baixado direto do Spotify. É proibido redistribuí-lo.
- Cada versão vence em 90 dias, então o app precisa avisar e atualizar.

**O risco principal:** o Spotify publica o Soloist para Linux, Mac e Windows, **não para Android** (confirmado). O projeto Square consegue rodar a versão Linux dentro do Android com adaptações próprias, sem alterar o programa do Spotify. Teríamos que construir a nossa adaptação. Pode deixar de funcionar com uma atualização do Android ou do Spotify. No desktop não há esse problema.

**Limites das regras do Spotify**
- Sem letras de outra fonte e sem crossfade nosso nas músicas dele.
- Sem download nem gravação.
- Não integrar com conteúdo de outro serviço. A área do Spotify fica separada da biblioteca local, o que reduz o risco, mas não o elimina.
- **Equalizador:** funciona tecnicamente, pois o som passa pelo app. Os termos proíbem modificar o conteúdo e não dizem se um equalizador conta. Fica desligado no Spotify até você decidir.

**Decidido em 28/12/2026:** o teste no S24 Ultra passou, então o Soloist é o caminho do Spotify. Ele fica **dentro do próprio player**, sem um segundo app. A integração foi adiantada da etapa 5 a pedido do usuário, e o `lab-soloist` saiu do projeto.

**Como funciona**
- `platform/spotify-android` roda o programa oficial, sem alteração, como um processo do app. A ponte em C entrega ao Android o som e a lista de redes.
- A Web API busca músicas e escolhe o que tocar. Pausar, pular e avançar vão direto ao Soloist, por um canal que só existe dentro do aparelho.
- Uma só notificação e os botões do fone comandam a fonte que tocou por último. Uma fonte pausa a outra, e as filas não se misturam.
- O login usa a página oficial, sem Client secret. Os tokens ficam cifrados pelo Android Keystore, e a chave do Soloist fica com o próprio Soloist, na área privada do app.
- Quem entrou abre o app na home do Spotify: tocadas recentemente, mais ouvidos, playlists e álbuns. As recomendações da home oficial não existem na API pública. As músicas do aparelho ficam em outra aba da barra flutuante. Puxar a tela para baixo atualiza a home.
- Parado por 5 minutos, o Soloist desliga. Ao tocar de novo, volta ao mesmo ponto.

**Antes de distribuir:** incluir o logotipo oficial na área do Spotify, os avisos de licença das bibliotecas do Debian e confirmar com o Spotify o uso do Soloist no Android.

**librespot, a segunda opção (30/12/2026, a pedido do usuário).** Na primeira abertura, e depois em *Conta e som*, a pessoa escolhe quem toca: Soloist, que é o padrão, ou librespot. O risco do librespot fica escrito embaixo da escolha. Isso muda a decisão anterior de não usá-lo.

| | Soloist | librespot |
|---|---|---|
| Origem | Programa oficial do Spotify | Projeto livre (MIT), que imita o protocolo **sem autorização** |
| Preparo | Baixar e criar uma chave | Já vem no app |
| Validade | 90 dias por versão | Não vence, mas pode parar a qualquer mudança do Spotify |
| Risco para a conta | Uso previsto pelo Spotify, mas não no Android | Contraria os termos. A conta pode ser limitada ou bloqueada |
| Contas novas | Funciona | Costumam falhar: o Spotify nega a chave do som ([issue 1649](https://github.com/librespot-org/librespot/issues/1649)), sem solução conhecida |

- Os dois exigem Premium. O app avisa do risco antes da troca e não tenta contornar a recusa da chave: explica e sugere o Soloist.
- `nativo/librespot` é um programa pequeno em Rust que roda como processo do app. Ele recebe e envia as mesmas mensagens do Soloist, então o player, a notificação e as telas são os mesmos. O som usa a mesma ponte.
- A escolha da música vai direto a ele. A Web API só fornece a lista das próximas.
- O librespot tem um login próprio no navegador (`SoundSignIn.kt`), separado do da API. Um Client ID do painel serve para a API, mas os servidores de música o recusaram com a conta real na 0.6.1. Por isso este login usa o identificador do Spotify de computador, o mesmo do librespot. Ele só aceita voltar para `http://127.0.0.1:5588/login`, então o app escuta nessa porta, só para o próprio aparelho, enquanto um serviço em primeiro plano o mantém acordado. O token vira uma credencial própria, guardada cifrada.
- O Spotify confere se o identificador combina com o sistema que o programa diz usar. O librespot no Android diria "android", e os pedidos seguintes ao login seriam recusados. `compilar_librespot.py` baixa o librespot na versão fixada e muda essa única linha para "linux".
- Se o Spotify recusar esse login, resta conectar pelo app dele, em Dispositivos.
- O que os amigos ouvem vem de um endereço interno do Spotify, `listening-activity/v1/feed`, com `presence-view/v1/buddylist` de reserva (`amigos.rs`). A tela mostra só quem a pessoa segue: o feed traz mais gente, então é cruzado com a lista de seguidos, relida a cada 10 minutos. Só funciona com o librespot. O app consulta ao abrir a tela Amigos e a cada 60 segundos enquanto ela está visível, nunca em segundo plano. Não é uma API pública e pode parar sem aviso.
- As credenciais ficam cifradas pelo Android Keystore e passam ao programa pela entrada dele, nunca por arquivo ou registro.
- Nada do som é gravado em disco.
- A versão é um ponto fixo do ramo de desenvolvimento, porque a 0.8.0 só guarda credenciais em arquivo aberto.

**Antes de distribuir:** incluir também os avisos de licença do librespot e das bibliotecas dele (MIT, Apache 2.0, MPL 2.0 e outras).

Se os dois deixarem de funcionar, o plano C é o app do Spotify tocar em segundo plano, comandado pela nossa tela.

### Servidor próprio
Outra fonte que combina com o projeto é tocar músicas suas guardadas em um servidor seu, como Jellyfin ou compatível com Subsonic. O áudio passa pelo nosso player, então equalizador, letras e temas funcionam. A interface `MusicProvider` já nasce preparada para isso, mas a implementação fica para a etapa 9.

### Nome e identificador do app
**VoltzMusic**, escolhido pelo usuário em 28/12/2026. Identificador `app.voltz.music`, da mesma família do app de vídeo (`app.voltz.player`). O identificador não deve mudar mais: mudar equivale a criar outro app. Falta a chave de assinatura definitiva, **antes de distribuir o app a alguém**; trocar a chave também exige reinstalar.

### Licença
Recomendo **Apache 2.0**: permite uso livre e inclui proteção sobre patentes.

## 3. Tecnologias

Combinação validada na etapa 0, em 28/12/2026. O Compose 1.13.0 já existe, mas exige o Android SDK 37.1, e o projeto usa o 37.0. Com ele viria também o Material 3 1.13.0. A etapa 3 não precisou dela: os componentes Expressive são desenhados no projeto.

| Parte | Escolha | Versão |
|---|---|---|
| Linguagem | Kotlin Multiplatform | 2.5.0 |
| Interface | Compose Multiplatform | 1.12.2 |
| Componentes Material 3 | Compose Material 3 | 1.9.0 |
| Compilação | Android Gradle Plugin | 9.5.3 |
| Reprodução no Android | Media3 / ExoPlayer | 1.11.2 |
| Banco de dados | Room | 2.8.5 |
| Preferências | DataStore | 1.3.0 |
| Injeção de dependências | Koin | 4.2.2 |
| Rede (letras online e servidor) | Ktor | 3.6.3 |
| Interface do relógio | Wear Compose Material 3 | 1.7.2 |

**Room em vez de SQLDelight:** é mantido junto com o Android, funciona também no desktop e pede menos SQL escrito à mão.

## 4. Organização

Poucos módulos no começo. Cada um só é dividido quando crescer de verdade.

```text
app-android/      aplicativo do celular: inicialização, permissões, serviço
app-wear/         aplicativo do relógio (etapa 7)
app-desktop/      Windows e Linux (etapa 10)
core/
  domain/         faixa, álbum, fila, letra, contratos. Kotlin puro
  data/           banco, preferências, repositórios
  dsp/            equalizador e efeitos. Kotlin puro, sem Android
platform/
  audio-android/  Media3, saída de áudio, sessão de mídia
  library-android/ leitura das músicas do aparelho
design-system/    os três temas, componentes e transições
features/         telas: player, biblioteca, busca, equalizador, letras, ajustes
providers/        servidor próprio (etapa 9). O Spotify fica em platform/spotify-android
```

**Regras de dependência**
- `core/domain` não conhece nenhum outro módulo.
- `features` fala com contratos do domínio, nunca com o Media3 diretamente.
- `core/dsp` não conhece temas nem telas.
- Só `platform` e os aplicativos usam APIs do Android.

O caminho de um toque em "tocar":

```text
tela → PlayerController (contrato) → serviço de reprodução → ExoPlayer → DSP → saída de áudio
  ↑                                        │
  └──────────── estado do player ──────────┘
```

O `PlayerController` é o que permite ter outro motor de áudio no desktop, já que o Media3 só existe no Android.

## 5. Áudio

### O problema principal
O ExoPlayer oferece duas saídas, e **nenhuma serve sozinha** (confirmado no código do Media3 1.11.1):

| Saída | O que acontece |
|---|---|
| Padrão | O áudio é reduzido para 16 bits **antes** dos processadores do app |
| Alta resolução (float) | Mantém a qualidade, mas **pula** os processadores do app |

Um equalizador feito do jeito comum perderia qualidade ou seria ignorado nos arquivos de alta resolução.

### A solução proposta
Colocar o nosso processamento **antes** da saída do ExoPlayer, envolvendo a peça chamada `AudioSink`:

```text
decodificador → converte para float 32 bits → nosso DSP → saída float do ExoPlayer → Android
```

O DSP recebe todos os formatos, sempre em float, e o ExoPlayer continua cuidando de relógio, pausa e troca de faixa. A etapa 1 existe para provar isso no seu celular antes de construir o resto.

**A testar na etapa 1**
- Se o decodificador FLAC do aparelho entrega 24 bits de verdade. Se não, usamos a biblioteca FLAC do Media3.
- O atraso entre mover uma banda e ouvir a mudança, causado pela memória de reprodução. Se incomodar, processamos mais perto da saída ou reduzimos essa memória com o equalizador aberto.
- Consumo de processador e bateria com a tela apagada.

### Cadeia do DSP

```text
pré-amplificação → equalizador gráfico → paramétrico → compressor → balanço → limiter
```

- Filtros biquad IIR, 10 bandas de 31 Hz a 16 kHz, ±12 dB.
- Mudanças suavizadas, para não estalar.
- A pré-amplificação automática usa o pico da **curva somada**. Bandas vizinhas se somam, então olhar só a banda mais alta não basta.
- Desligado significa desligado: as amostras passam sem alteração.
- Nenhuma alocação de memória durante a reprodução, para evitar falhas no som.
- Começa em Kotlin. Só vai para C++ se a medição mostrar necessidade.
- Um perfil por saída: alto-falante, cada fone Bluetooth, fone com fio.

### Formatos

| Formato | Situação | Etapa |
|---|---|---|
| FLAC, WAV, MP3, AAC, Opus | Suportados pelo Media3 e pelo Android | 2 |
| ALAC | Precisa da extensão FFmpeg, compilada à parte | 6 |
| AIFF | O Media3 não tem leitor. Escrevemos um | 6 |
| APE | Sem leitor no Media3 e fora da lista da extensão FFmpeg. Só se fizer falta | Sem data |

O FFmpeg usa licença LGPL, com obrigações próprias na distribuição. Por isso a extensão ficará isolada e opcional.

### Informação honesta de qualidade
A tela separa o que é o **arquivo** (por exemplo, FLAC 24/96) do que está **saindo do app**. O Android ainda pode converter o som depois disso, e o Bluetooth comprime. O que não for possível descobrir aparece como desconhecido, nunca como suposição. Nenhum arquivo é chamado de "sem perdas" só pela extensão.

### Troca de faixa e bit-perfect
- **Sem pausa entre faixas:** recurso do ExoPlayer, entra na etapa 2.
- **Crossfade:** o ExoPlayer não tem pronto. Exige dois players coordenados, então fica na etapa 6. Não atua entre faixas seguidas do mesmo álbum.
- **Bit-perfect:** exige Android 14 ou mais novo, saída USB e suporte do fabricante (confirmado). Sem DAC para testar, fica fora do plano. Nesse modo, equalizador e volume por software não podem atuar.

## 6. Biblioteca e letras

- As músicas vêm do índice do Android (`MediaStore`), com atualização incremental. Guardamos no nosso banco o que ele não oferece: favoritas, histórico, playlists e detalhes técnicos.
- Ordem de busca das letras: arquivo `.lrc` → letra embutida na música → internet, se você ativar.
- **Arquivos `.lrc`:** a permissão de áudio do Android não dá acesso a eles. O app vai pedir que você **escolha a pasta de músicas** uma vez.
- **Letras online (LRCLIB):** desligadas por padrão. Não exigem conta (confirmado). A consulta envia título, artista e, para acertar mais, álbum e duração. O app avisa isso antes de ativar.

## 7. Temas

Cada tema implementa os **mesmos componentes** com desenho próprio: controles, barra de progresso, cartões, navegação, gráfico do equalizador. As telas dizem *o que* mostrar, e o tema decide *como*. Assim nenhum tema vira só uma troca de cores.

- **Troca de tema:** o tema antigo vira uma imagem congelada, e o novo é revelado com a transição aprovada. A música e a posição na tela não são afetadas.
- **Ajustes:** claro, escuro, sistema, preto puro e visuais leves. A redução de movimento do Android é respeitada.

**Vidro conforme a versão do Android**

| Android | Efeito |
|---|---|
| 13 ou mais novo | Desfoque e distorção de lente |
| 12 | Só desfoque |
| 10 e 11 | Superfície translúcida, sem desfoque |

Para o vidro, avalio a biblioteca Backdrop (2.0.2, compatível com Compose Multiplatform). Ela fica atrás de uma interface nossa, para poder ser trocada.

## 8. Relógio

App próprio para Wear OS, em duas fases:

1. **Controle:** capa, controles, volume, fila, favoritas e letra do que toca no celular.
2. **Independente:** músicas copiadas para o relógio, tocando em fones Bluetooth sem o celular.

- Os dois apps precisam ter o **mesmo identificador e a mesma assinatura** (confirmado).
- **Tema:** "Seguir o celular" é o padrão, com opção de escolher um só para o relógio. O visual fica sempre escuro.
- **Reconexão:** o relógio guarda o último tema e deve atualizar ao reconectar. A página oficial que consultei não descreve esse caso, então será testado.
- **Privacidade:** longe do Bluetooth, os dados podem passar pelos servidores do Google, criptografados de ponta a ponta (confirmado). Enviamos só o necessário para o que está tocando.

## 9. Instalação e distribuição

O Android está passando a exigir registro do desenvolvedor. No Brasil a regra começou em 30/09/2026, por enquanto só para **lojas participantes**. Instalar o arquivo direto ainda não mudou, mas a exigência geral está prevista para **2027** (confirmado). Pensando já nessa fase:

- **No seu celular e relógio:** instalar com ADB, por cabo ou Wi-Fi, continua sem exigir registro.
- **Para amigos:** existe uma conta gratuita de distribuição limitada, para até 50 aparelhos autorizados, sem documento de identidade. Uma página do Google cita 20, então vale conferir na hora.
- **Para o público:** vai exigir registro completo, ou que cada pessoa use o processo avançado de instalação do Android.

O código pode ser publicado sem nada disso.

## 10. Etapas

Cada etapa termina com algo instalável e só avança depois da sua aprovação. As etapas 0 a 4 formam a **primeira entrega**.

### Etapa 0: Fundação
Repositório, módulos, compilação e testes automáticos.
**Pronta quando:** um app vazio compila, abre no S24 Ultra e os testes rodam com um comando.

### Etapa 1: Prova do áudio
App simples, sem visual final: abre um arquivo, toca e aplica o equalizador.
**Pronta quando:**
- FLAC 24/96 passa pelo DSP em float sem ser reduzido a 16 bits;
- com o equalizador desligado, as amostras saem idênticas às que entraram;
- a resposta medida de cada banda bate com a calculada, com até 0,5 dB de diferença;
- 30 minutos com a tela apagada, sem falhas no som.

**Teste em paralelo:** rodar o Soloist no S24 Ultra e tocar uma música com a sua conta. O resultado decide entre o Soloist e o plano B, sem travar as etapas seguintes.

Se o caminho do áudio falhar, revisamos a seção 5 antes de seguir.

**Resultado até agora (28/12/2026)**

| Critério | Computador e emulador | S24 Ultra |
|---|---|---|
| FLAC 24/96 em float, sem redução | Confirmado | **Confirmado**: o decodificador entrega 24 bits reais |
| Equalizador desligado: amostras idênticas | Confirmado: 0 diferentes, em um FLAC real | O app informa que não altera o som; a comparação amostra a amostra foi feita só no emulador |
| Curva de cada banda até 0,5 dB | Confirmado: menos de 0,05 dB, de 44,1 a 192 kHz | Mesmo código |
| 30 minutos com a tela apagada | Não aprovado: tocou 31 min, com 17 falhas, enquanto o computador compilava e rodava outro emulador. O celular decide; se falhar, aumentar a reserva de som com a tela apagada | **Aprovado**: 0 falhas, informado pelo usuário |
| Atraso do equalizador | De 280 a 320 ms, com reserva de 250 ms | 501 ms. Reduzir na etapa 4, com a tela do equalizador |
| Processador com a tela apagada | **4,6%** de um núcleo na 0.1.2, contra 16% antes. O player acorda só quando metade da reserva de som foi usada, e o FLAC de teste passou a ter blocos de 4096 amostras, como os comuns | **16,4%** na 0.1.4 em 5 min 21 s, 0 falhas, contra 45,8% na 0.1.0. A pausa do teste mudo vinha de um aparelho Bluetooth, por tecla de mídia |
| Custo com o equalizador desligado | 0,6 a 1,9% de um núcleo | 5,8%, em versão de teste sem otimização. Medir de novo na versão final |
| Soloist | A versão x86_64 executa, aceita comandos e aparece na rede | **Aprovado** (0.1.1): login, sessão restaurada e música em ritmo de 100%, sem falhas |

A curva somada de bandas vizinhas passa do valor de cada uma (dez bandas em +12 dB chegam a +18,4 dB). A pré-amplificação automática usa esse pico somado.

### Etapa 2: Player e biblioteca
Permissões, leitura das músicas, fila, aleatório, repetição, reprodução sem pausa, segundo plano, notificação, tela de bloqueio, botões do fone, favoritas, playlists, histórico e retomada.
**Pronta quando:** funciona em modo avião, sobrevive ao fechamento do app e continua de onde parou.

**Resultado no emulador (28/12/2026, versão 0.2.0)**

| Critério | Resultado |
|---|---|
| Modo avião | Confirmado. Desde a 0.3.0 o app pede a permissão de internet, usada só na área do Spotify |
| Fechar nos recentes | Tocando, a música continua. Pausada, o serviço e a notificação encerram |
| Continuar de onde parou | Confirmado, inclusive pelo botão do fone com o processo morto. Em queda repentina, perde no máximo 15 s |
| Sem pausa entre faixas | Confirmado: um FLAC cortado em dois saiu sem faltar nem sobrar amostra, em teste automático |
| Arquivo danificado, apagado ou sem decodificador | Pulado, com aviso |
| Arquivo movido ou renomeado | Mantém favoritas e playlists |
| 3.009 músicas | Rolagem com 3% de quadros atrasados, sem placa de vídeo; fila inteira no aleatório sem travar |

No S24 Ultra, o usuário informou que tudo funcionou, depois de receber como roteiro: notificação, tela de bloqueio, fechar nos recentes e fone Bluetooth. Não verificado: Android 10, sem imagem instalada. ALAC depende do aparelho até a etapa 6.

### Etapa 3: Três temas
Telas de início, biblioteca, busca, player e ajustes nos três temas, em claro e escuro, com mini player e transições.
**Referência:** `referencias/temas-app-de-video.mp4`, os mesmos três temas no app de vídeo do usuário, além dos mockups aprovados.
**Pronta quando:** trocar o tema durante a música não interrompe o som nem muda de tela, e a rolagem fica fluida no S24 Ultra.

**Situação em 28/12/2026: entregue na 0.4.0, falta confirmar no S24 Ultra.** Conferido no emulador (Android 16, sem placa de vídeo), com músicas mudas:

| Verificação | Resultado |
|---|---|
| Telas | Início, biblioteca, busca, fila, player, ajustes e Spotify vistos nos três temas. Claro, escuro, preto puro, letra em 1,5 vez e celular deitado vistos nas telas principais, não em toda combinação |
| Troca de tema com música tocando | O som seguiu, a tela e o ponto da rolagem ficaram iguais |
| Rolagem com 3.020 músicas, quadros atrasados | Nothing 0%, HyperOS 7% a 8% (2% com visuais leves), Material 10% antes da última melhoria |
| Contraste de texto com 216 combinações de cores de capa | Aprovado em teste automático |
| Spotify | Telas vistas com dados simulados, sem a conta real |

Diferenças em relação aos desenhos:

- A 0.4.1 trouxe a barra flutuante, a pedido do usuário: Início, Buscar, Celular e Ajustes, com desenho próprio em cada tema. Ela substitui a troca de área no alto e o menu da home. Conta e som do Spotify ficam em Ajustes.
- "Celular" mostra músicas, pastas, álbuns, artistas e playlists. A busca é uma só, com escolha entre Spotify e Celular, sem misturar os resultados.
- A 0.5.0 refez a navegação a partir de um vídeo de referência: barra com Início, Novidades, Rádio, Celular e Buscar, que encolhe ao descer a lista. Os Ajustes saíram da barra e abrem pela foto do perfil, no alto, ao lado dos Amigos. O player é uma folha que cresce do mini player acompanhando o dedo (`PlayerSheet.kt`). O carrossel de capas grandes fica em `Hero.kt`.
- Limites da API do Spotify que moldaram a 0.5.0: a lista de lançamentos foi removida, então Novidades junta os álbuns recentes dos artistas mais ouvidos e a busca `tag:new`. Não há rádio pública: ela toca uma música e depende da reprodução automática do Spotify. Não há atividade nem lista de amigos: a tela Amigos depende do librespot.
- **Player refeito na 0.7.0 (30/12/2026, a pedido do usuário):**
  - A capa vai de ponta a ponta e se dissolve nas próprias cores, também nas músicas do Spotify. **Isso sai das regras de desenho do Spotify**, que pedem a capa inteira, sem corte nem efeito. Foi um pedido explícito e vale só para o player; o resto do app segue a regra. Rever antes de distribuir.
  - Cinco seções na mesma tela: player, letra, fila, equalizador e créditos. O único "Abrir no Spotify" do player fica em Créditos, além do que inicia um Jam.
  - Letra e créditos do Spotify vêm do próprio Spotify, pelo librespot (`pesquisas.rs`). Com o Soloist não há letra. Nas músicas do aparelho, vêm do arquivo. Faltam o `.lrc` separado e a busca na internet.
  - A rádio usa a do próprio Spotify com o librespot. Com o Soloist, a Web API não tem rádio, então o app junta músicas dos mesmos artistas.
  - Aleatório e repetir: o app guarda a escolha, envia ao motor sempre que ele começa e confere depois. `compilar_librespot.py` também corrige o librespot, que desligava o "repetir uma" ao pular de música.
  - Outros aparelhos da conta são comandados pela Web API, consultada a cada 5 s com o player à vista. O Jam só pode ser criado no app do Spotify, e o librespot não acompanha um.
  - Para ver o player no emulador, use `-gpu host`: o vídeo por software do emulador fecha sozinho nessa tela.
- **Fila, som e colunas do Nothing na 0.7.1 (30/12/2026):**
  - A fila vem do próprio librespot (`fila.rs`), na hora em que a ordem muda. Antes o app esperava 1,5 s e perguntava à Web API. O motor pede ao Spotify, de uma vez, o nome das músicas que ainda não conhece; a Web API ficou de reserva e para os outros aparelhos.
  - O librespot entrega o som sem limitar os picos, e muitas músicas passam do máximo ao serem descomprimidas (0,5 dB num teste feito aqui). O Android corta o excesso, o que distorce os trechos altos. Agora cada música é abaixada só o que o pico dela pede, mais 1 dB de folga. Não há compressão nem volume igualado entre músicas.
  - O volume do Spotify Connect não mexe mais no som daqui: valem os botões do celular.
  - Créditos mostra o arquivo recebido. O librespot vai até Ogg Vorbis de 320 kbps; sem perdas, só com o Soloist.
  - As colunas do Nothing acendem aos poucos e balançam em volta do ponto da música. Param em pausa e com visuais leves.
- A 0.4.1 é reduzida pelo R8: o APK caiu de 40 MB para 13 MB. As classes do projeto são mantidas inteiras em `regras-r8.pro`.
- Com duas placas de vidro na tela, o HyperOS calcula o vidro em meia resolução e guarda a sombra pronta. No emulador, sem placa de vídeo e com música tocando, os quadros atrasados na rolagem caíram de 39% para 14% a 17%, e ao abrir e fechar o player, de 44% para 18% a 28%. Falta medir no S24 Ultra. Os visuais leves tiraram quase todo o atraso da rolagem (menos de 1%).
- A letra da música entra na etapa 4. O player ainda não mostra o lugar dela.
- As colunas do Nothing são decorativas: cada música tem um desenho fixo, que não vem do som.
- As capas do Spotify aparecem inteiras, sem recorte, dissolução ou selo, por exigência dele.
- Os componentes Expressive foram desenhados no projeto, sem trocar a versão do Compose.

### Etapa 4: Equalizador e letras
Equalizador gráfico, predefinições, pré-amplificação, limiter, perfis por saída e letras locais sincronizadas.
**Pronta quando:** os ajustes persistem e mudam sozinhos ao trocar de saída. **Fim da primeira entrega.**

### Depois da primeira entrega

| Etapa | Conteúdo |
|---|---|
| 5. Spotify | Busca, playlists e reprodução. **Adiantada**, na versão 0.3.0: testada com um Spotify simulado, e o usuário confirmou que tocou no S24 Ultra |
| 6. Áudio avançado | Paramétrico, compressor, espectro, crossfade, ALAC, AIFF e letras online |
| 7. Relógio, fase 1 | Controle do celular, com tema sincronizado |
| 8. Relógio, fase 2 | Reprodução no próprio relógio |
| 9. Servidor próprio | Músicas suas no Jellyfin ou compatível, e descoberta de fontes por JSON |
| 10. Desktop | Windows e Linux, com outro motor de áudio |

A etapa 7 pode vir antes da 6, se o relógio for mais importante para você.

## 11. Riscos

| Risco | Como lidamos |
|---|---|
| DSP em alta resolução não funcionar como previsto | Etapa 1 antes de qualquer tela |
| Soloist não rodar ou parar de rodar no Android | Teste na etapa 1, librespot como segunda opção e o app do Spotify como última |
| Spotify bloquear a conta ou o acesso do librespot | Aviso embaixo da escolha, e o Soloist continua sendo o padrão |
| Vidro pesado para o celular | Medir na etapa 3; visuais leves sempre disponível |
| Três temas triplicarem o trabalho | Telas únicas e componentes por tema |
| Fabricantes encerrarem o app em segundo plano | Serviço de mídia oficial e teste longo na Samsung |
| Versões novas incompatíveis entre si | Travar a combinação na etapa 0 |

## 12. Testes

- **DSP:** automáticos, com sinais gerados e comparação com a curva teórica.
- **Fila, letras e repositórios:** testes de unidade.
- **Temas:** comparação de imagens de cada tela, nos três temas, claro e escuro.
- **Áudio, Bluetooth e bateria:** no aparelho, com roteiro. Preciso da sua ajuda para ouvir e confirmar.
- Só usamos arquivos de áudio gerados por nós ou de licença livre no repositório.

## Fontes

- Media3: [código do DefaultAudioSink 1.11.1](https://github.com/androidx/media/blob/1.11.1/libraries/exoplayer/src/main/java/androidx/media3/exoplayer/audio/DefaultAudioSink.java), [formatos suportados](https://developer.android.com/media/media3/exoplayer/supported-formats)
- Bit-perfect: [atributos de mixer preferidos](https://source.android.com/docs/core/audio/preferred-mixer-attr)
- Vidro: [RuntimeShader](https://developer.android.com/reference/android/graphics/RuntimeShader), [Backdrop](https://github.com/Kyant0/AndroidLiquidGlass/releases)
- Spotify: [política para desenvolvedores](https://developer.spotify.com/policy), [SDK do Android](https://developer.spotify.com/documentation/android)
- Soloist: [visão geral](https://developer.spotify.com/personal/documentation/soloist), [downloads e regras](https://developer.spotify.com/personal/documentation/soloist/reference/downloads-and-updates), [chave](https://developer.spotify.com/personal/documentation/soloist/concepts/authentication), [termos](https://developer.spotify.com/terms), [adaptação do Square](https://github.com/Lelonio/Square/blob/master/soloist/README.md)
- librespot: [código e avisos](https://github.com/librespot-org/librespot), [chave de som negada a contas novas](https://github.com/librespot-org/librespot/issues/1649)
- Letras: [LRCLIB](https://lrclib.net/docs)
- Relógio: [Data Layer](https://developer.android.com/training/wearables/data/overview), [áudio no Wear OS](https://developer.android.com/training/wearables/apps/audio)
- Distribuição: [perguntas frequentes](https://developer.android.com/developer-verification/guides/faq), [distribuição limitada](https://developer.android.com/developer-verification/guides/limited-distribution)
- Versões: repositórios Maven Central e Google Maven, consultados em 28/12/2026
