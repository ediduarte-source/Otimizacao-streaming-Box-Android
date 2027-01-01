# APM888 Launcher v4

Launcher Android nativo (Java, sem Gradle) para a box APM888 — Android 9,
tela 1024x600, tema **preto**, layout inspirado na central JBL.

- Pacote: `com.apm888.launcher.v4` · versionCode 421 · versionName 4.2.1
- Coexiste com o launcher atual (HOME + DEFAULT + LAUNCHER); só vira padrão
  se for escolhido nas configurações do Android.

## Tela

- **Barra de status**: relógio, data e conectividade discreta à direita
  (sinal LTE com barras/dBm, dados móveis desde o boot, GPS ±m), como
  no launcher anterior.
- **Coluna Música**: capa do álbum real da sessão (bitmap dos metadados
  ALBUM_ART/ART/DISPLAY_ICON, ou download da URI; fallback ícone do app
  fonte, sem símbolo genérico), título/artista, fonte (ícone + nome do
  app que está tocando) e letra
  sincronizada do [LRCLIB](https://lrclib.net) **sempre visível**
  (linha anterior / atual / próxima), progresso e controles
  anterior / play-pause / próxima via MediaSession.
- **Coluna central — Radar** (sem marca): status "Sem alerta" /
  "ALERTA DE RADAR", detalhe da notificação com a marca removida
  ("radarbot" → "Radar", promoções gold/assinatura ignoradas) e placa
  circular preta de borda vermelha, numero branco com o limite, só quando o alerta
  anuncia km/h entre 20 e 120, múltiplo de 10.
- **Coluna central — Velocidade**: só a velocidade GPS grande em km/h
  (vermelha acima do limite anunciado; placa de limite ao lado quando o
  radar anuncia). Sem bateria/dados/viagem no card.
- **Coluna Navegação**: toque abre o Waze (`com.waze`).
- **Dock inferior**: 7 itens equidistantes — Início · Waze · Música
  (Apple Music > YouTube Music > Spotify) · grade **Apps** em círculo
  branco no **centro exato** (4º de 7) · YouTube · slots dos **dois
  últimos apps** abertos (histórico em SharedPreferences `recent_apps`,
  migrando o antigo `last_app`; padrão YouTube Music + próximo padrão
  instalado, apps fixos não entram). Ícones reais da dock em **preto e branco**
  (filtro de saturação zero, pedido do dono); cards seguem coloridos.
- **Painel de apps**: overlay em grade de 5 colunas com ícones reais;
  tocar lança o app e alimenta os slots dos dois últimos apps.
- Sem card de telefone.

## Componentes

| Arquivo | Papel |
|---|---|
| `MainActivity.java` | UI programática, GPS, bateria, dados, dock e overlay |
| `MediaBridgeService.java` | NotificationListener: sessões de mídia + notificações de radar/navegação |
| `NavAccessibilityService.java` | Acessibilidade somente-leitura: manobra/distância/ETA da tela do Waze/Maps |
| `Lyrics.java` | Busca LRCLIB (`syncedLyrics`) e parse `[mm:ss.xx]` |
| `State.java` | Estado compartilhado UI/serviço, `transport(long)` |
| `BootReceiver.java` | Só log no boot (ADB Wi-Fi `persist.adb.tcp.port=5555` e Tailscale já são garantidos na box) |

Permissões: localização, rede/internet e boot. O acesso a notificações
precisa ser liberado pelo usuário (Configurações > Notificações) para
música e radar funcionarem; a tela mostra o atalho enquanto não estiver.

## Build (sem Gradle)

Requer a toolchain irmã em `../toolchain` (JDK + SDK build-tools 34.0.0 +
plataforma android-28):

```sh
scripts/build-apk.sh
```

Pipeline: `aapt2` → `javac -source 8` → `d8` → `zipalign` → `apksigner`,
assinando com `app/apm888-v4-release.keystore` (alias `apm888v4`, senha
local de dev no script; keystore fora do git). Saída:
`dist/APM888-Launcher-v4.apk`, terminando com `BUILD OK`.

## v4.0.2 / v4.0.3 (01/01/2027)
- v4.0.2: ícones da dock menores a pedido do dono (44→32dp, círculo Apps
  56→44dp, rótulos 13→11sp, dock mais fina, altura devolvida aos cards).
- v4.0.3: botão Início troca a letra "A" por "Ed" (de Edicarlos); ícone do
  app redesenhado com "Ed". Instalada na box como HOME padrão, tela cheia.

## v4.0.4 (01/01/2027)
- Card de música: capa do álbum real + fonte (ícone/nome do app tocando);
  símbolo genérico removido. Fallback da capa = ícone do app fonte.
- Card Dados do carro sem bateria (box ligada direto na fonte):
  só velocidade + dados móveis.

## v4.0.5 (01/01/2027)
- Dock inferior: ícones equidistantes — os 6 itens (Início, Waze, Música,
  círculo Apps, YouTube e slot do último app) ocupam faixas de mesma
  largura (peso 1 cada), com o círculo Apps centrado na sua faixa; mesma
  distância centro a centro entre todos.
- Acumula a v4.0.4 (capa + fonte da música; Dados do carro sem bateria,
  com sinal LTE, GPS e viagem), ainda não instalada na box.

## v4.0.6 (01/01/2027)
- Card Navegação com dados reais, sem logo do Waze: seta da próxima
  manobra (derivada do texto anunciado), manobra/via e ETA/distância
  lidos da notificação do Waze/Google Maps pelo notification listener
  (extras + RemoteViews via reflection, como a v3 lia). Sem rota ativa:
  via atual por GPS/geocoder + rumo/velocidade e estado honesto
  "Sem rota ativa". Toque abre o app da rota (ou o Waze).
- Acumula v4.0.4 + v4.0.5 (dock equidistante), ainda não instaladas.

## v4.0.7 (01/01/2027)
- Card de informação do carro simplificado a pedido do dono: só a
  velocidade grande (placa de limite ao lado quando houver alerta).
- Conectividade (sinal LTE, dados móveis, GPS) volta pra barra de
  status superior, discreta com ícones, como no launcher anterior.
- Acumula v4.0.4–v4.0.6, ainda não instaladas na box.

## v4.0.8 (01/01/2027)
- Ícones da dock inferior em preto e branco, a pedido do dono: filtro
  monocromático (saturação zero) nos ícones reais de Waze, Música,
  YouTube e slot do último app. "Ed" e círculo Apps já eram P&B.
  Capa do álbum e fonte da música nos cards continuam coloridas.
- Acumula v4.0.4–v4.0.7, ainda não instaladas na box (offline;
  v4.0.3 rodando como HOME). Instalar por cima quando conectar.

## v4.0.9 (01/01/2027)
- Dock inferior ganha mais um slot de app recente a pedido do dono:
  7 itens equidistantes (Início, Waze, Música, Apps, YouTube, último app
  e segundo último app), com o círculo **Apps exatamente no centro**
  (4º de 7). Histórico dos dois recentes em `recent_apps`, migrando o
  antigo `last_app`; abrir um app pelo painel empurra o anterior pro
  segundo slot, e tocar num slot o promove a mais recente.
- Ícones da dock seguem em preto e branco.
- Acumula v4.0.4–v4.0.8, ainda não instaladas na box (offline;
  v4.0.3 rodando como HOME). Instalar por cima quando conectar.

## v4.1.0 (01/01/2027)
- Distribuição proporcional e organizada a pedido do dono: grade única
  de respiros (margem externa 16dp alinhada entre status/cards/dock,
  vãos de 8dp entre colunas e entre Radar/Velocidade), colunas
  reequilibradas (Música 1,22 · centro 1,0 · Navegação 0,92), cards com
  padding/raio uniformes (16/12dp, raio 16dp) e fim do desalinhamento
  inferior dos cards centrais.
- Tipografia recalibrada numa escala só (rótulos 12sp, títulos 21–24sp,
  velocidade 76sp, seta de navegação 48sp) e capa 76dp, sem vazios nem
  apertos na área útil real (~803×470dp).
- Dock de 7 itens equidistantes com caixas de ícone iguais (36dp,
  inclusive o círculo Apps, agora também com rótulo "Apps") e linhas de
  base dos rótulos alinhadas; Apps segue no centro exato, P&B mantido.
- Acumula v4.0.4–v4.0.9, ainda não instalada na box (offline;
  v4.0.3 rodando como HOME). Instalar por cima quando conectar.
- Design/UX (skills frontend-design + web-design-guidelines adaptadas
  ao automotivo): contraste dos textos secundários elevado, borda
  sutil nos cards sobre o preto, borda vermelha no card Radar durante
  alerta, números tabulares (relógio/velocidade/tempo, sem jitter),
  alvos de toque ≥56dp na dock (slot inteiro clicável, inclusive Apps)
  e 72×52dp no transporte, feedback ripple ao tocar, descrições de
  acessibilidade e estado vazio honesto da letra ("Letra não
  encontrada").

## v4.1.1 (01/01/2027)
- Barra de progresso da música tocável: tocar salta, arrastar busca
  (seek via MediaSession), alvo de 48dp, bolinha de 24dp, tempo atual
  à esquerda e total à direita; durante o arrasto o tick não sobrescreve.
- Tela de configurações (engrenagem na barra de status), tema preto,
  opções persistidas: apps fixos da dock (navegação/música/vídeo,
  girando entre instalados), tamanho da letra (P/M/G), mostrar/ocultar
  conectividade na barra e cor de destaque (branco/verde/azul/laranja,
  aplicada na barra de progresso e na letra atual).
- Acumula v4.0.4–v4.1.0, ainda não instalada na box (offline;
  v4.0.3 rodando como HOME). Instalar por cima quando conectar.

## v4.1.2 (01/01/2027)
- Retomada de mídia ao iniciar ("a mídia, sempre executa de onde
  parou, ao iniciar"): o serviço grava último app/faixa/posição
  (throttle 4 s); ao subir a home, 1x por boot, retoma — sessão viva:
  seek pra posição salva (mesma faixa) + play; app fechado: botão de
  mídia direcionado ao pacote e, se não bastar, abre o app, dá play e
  volta pra home. Um comando por tentativa, tentativas espaçadas
  (2,5 s), máx. 3, single-flight e arbitragem (pausa outro app
  tocando antes do play). Configurável em Configurações >
  "Retomar mídia ao iniciar" (ligado por padrão).
- Acumula v4.0.4–v4.1.1, ainda não instalada na box (offline;
  v4.0.3 rodando como HOME). Instalar por cima quando conectar e
  testar a retomada num boot real.

## v4.1.3 (01/01/2027)
- Correção da sobreposição no card de música: a trilha da barra de
  progresso era esticada pros 48dp inteiros (bloco cinza sobre os
  comandos); inset vertical de 21dp nas camadas deixa a trilha fina
  (6dp) centrada, alvo de toque de 48dp mantido.
- Tocar no ícone Música da dock ou na capa/título/fonte do card abre
  o app de música atual (fonte da sessão; sem sessão, último app de
  mídia salvo; depois o fixo configurado).
- Instalada e testada na box (HOME v4): toque no ícone abriu o
  TuneIn, fonte atual; screenshot teste-remoto/home-v413-full.png.

## v4.1.4 (01/01/2027)
- Card de música redistribuído: capa/cabeçalho fixos, letra flexível,
  progresso/controles fixos e respiro claro acima da dock.
- Instalada na box como HOME, screenshot teste-remoto/home-v414-full.png.

## v4.1.5 (01/01/2027)
- Tocar no card Radar abre o app de radar instalado (Pro se houver,
  senão Free), igual ao comportamento do card/app de música.
- O card continua sem marca: só "RADAR", status e placa de limite.

## v4.1.6 (01/01/2027)
- Velocidade vermelha ao ultrapassar o limite da via, branco abaixo,
  com placa do limite ao lado. Limite vem de Waze/Maps (notificação,
  contexto explícito de limite) ou do alerta de radar; vale o menor
  vigente, limite da via expira em 3 min sem atualização e nunca é
  inventado sem anúncio.

## v4.1.7 (01/01/2027)
- Card Radar sem detalhe de status do app (sem marca duplicada):
  sem alerta mostra só "Sem alerta" e, se anunciado, o limite da via.

## v4.1.8 (01/01/2027)
- Mini-card do limite de velocidade ao lado da velocidade, acima do
  "km/h": branco com borda vermelha e numero do limite quando
  conhecido (vermelho se acima dele); escuro e discreto com "--"
  quando nenhuma fonte anuncia limite. Velocidade vermelha acima do
  limite mantida.

## v4.1.9 (01/01/2027)
- Manobra de navegação via acessibilidade (porte da v3
  `RadarDismissService.captureActiveNavRoute` + `externalNav` TTL):
  a notificação do Waze só diz "Ativo. Toque para abrir", então o novo
  `NavAccessibilityService` (config `res/xml/nav_accessibility_config.xml`,
  só `com.waze`/`com.google.android.apps.maps`, sem gestos/cliques) lê a
  tela do Waze/Maps em primeiro plano — distância (ex.: 300 m),
  manobra/via e ETA/chegada — e guarda no `State` com TTL de 10 min.
  Card Navegação mostra seta (← esquerda, → direita, ↑ em frente),
  manobra/via e distância • ETA; sem rota ativa segue honesto
  ("Sem rota ativa" + via/rumo/velocidade do GPS), e a notificação idle
  do Waze não apaga a captura fresca. Logs `APM888-NavA11y`
  (`NAV_CAPTURE` / `NAV_SCAN_NO_ROUTE`). Serviço habilitado via
  `settings secure enabled_accessibility_services` preservando os
  existentes (tinker + v3 RadarDismiss).

## v4.2.0 (01/01/2027)
- Manobra de navegação (v4.1.9) + botão flutuante "Ed" sobre outros
  apps (um toque volta pra tela inicial, arrastar muda de lugar) +
  limite de velocidade lido da placa na tela do Waze/Maps e do
  RadarBot via acessibilidade, último limite válido persistido por
  15 min + fonte dos radares configurável (Waze ou RadarBot) nas
  Configurações, clique no card abre o app da fonte.
- Compilada, não instalada (box offline; nela seguia a v4.1.8).

## v4.2.1 (01/01/2027)
- Limites de velocidade com fundo preto (pedido dele): mini-card do
  limite ao lado da velocidade e placa circular do card Radar agora
  têm fundo preto, borda vermelha mantida e número branco legível;
  acima do limite o número fica vermelho vivo. Sem limite anunciado
  segue o "--" discreto.
- Acumula a v4.2.0, ainda não instalada (box offline). Instalar por
  cima quando conectar, conceder overlay e habilitar o serviço de
  acessibilidade de navegação preservando os existentes.
