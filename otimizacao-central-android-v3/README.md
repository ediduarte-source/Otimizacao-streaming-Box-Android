# Otimização Central Android — APM888 v3.8.0 (Ultra-Leve + Launcher Nativa)

Versão **v3.8.0** dedicada à **Streaming Box APM888 (`ss80x_64` | `APM888-NA-00-00` | Android 9 | Qualcomm Snapdragon 450 `SDM450` / Adreno 506 | 4 GB RAM | Tela 7" `1024×600`)**.

Ao instalar a **v3**, o instalador automático **desativa (de forma 100% reversível)** os serviços desnecessários da box, instala a **APM888 Launcher v3 nativa (~61 KB)**, ativa leitura em tempo real de mídia/rotas/radares, habilita janelas **Freeform Real** (sem sobreposição da dock), ativa o fechamento automático da oferta do RadarBot e protege Waze, RadarBot, Apple Music, Amazon Music, YouTube e ZLink contra encerramento de RAM.

## Nova home v3.8.0 (design aprovado em protótipo)

- **Um acento + cor semântica:** azul como acento único; verde = ok, âmbar = atenção, vermelho **só** para radar/alerta. Saiu o arco-íris decorativo (rosa/roxo/ciano).
- **Ícones vetoriais** (`res/drawable/ic_*.xml`) na dock, controles de mídia e topbar, no lugar de glifos/emoji.
- **Leitura ao volante:** manobra/rota a 30sp, título da música a 21sp, letra atual a 20sp (anterior/próxima a 15sp), relógio a 28sp.
- **Alvos ≥ 48dp com ripple** e `contentDescription`: pills da topbar, ajuste ±0,5s da letra, botão Fixar da gaveta de apps; play a 72dp.
- **Topbar enxuta:** hora, data, rede e tema dia/noite. O medidor/Turbo RAM saiu da home e vive no painel **Apps** (mesma função, um toque).
- **Radar dominante:** com alerta ativo, o card de radar cresce (título a 32sp, fundo vermelho), a coluna de navegação vai a 52% e a mídia compacta (capa menor) **sem esconder a letra** — a letra sincronizada fica sempre visível, sem modo de recolhimento.
- Mantidos: dock esquerda, divisão ~45/55, tema dia/noite, Freeform/fullscreen, retomada inteligente e toda a lógica de mídia/navegação/radar.
- **APK:** o `dist/APM888-Launcher-v3.apk` ainda é o binário v3.7.5; recompilar com `scripts/build-apk.sh` na máquina com o toolchain Android para gerar o v3.8.0.

## Destaques da v3.7.5

| Recurso | v2 (Launcher externa) | v3.7.5 (Nativa APM888) |
| :--- | :--- | :--- |
| **Tamanho do APK** | ~37 MB (DUDU Launcher) | **~62 KB** (Java/Android API 28 puro, zero AndroidX) |
| **RAM Livre na Home** | ~1,1 GB | **~1,5 – 2,0 GB livres** |
| **Início Automático em 2º Plano** | Não possui | Ao ligar/voltar, **deixa o Waze rodando** e **retoma a última música ou vídeo** em 2º plano, mantendo sempre a **Página Inicial** visível (sem tela cheia) |
| **Proporção da Home** | Fixa | **45% Navegação / 55% Mídia** com fontes automotivas ampliadas |
| **Apps na Dock** | Tela cheia sobreposta | **Freeform Real (`windowingMode=5`)**: apps redimensionam exatamente na área delimitada |
| **Tela Cheia 100%** | Não possui | Botão **`⛶ Full`** logo após a data + botão flutuante arrastável **`⤡`** para restaurar |
| **Trajeto & Radares na Home** | Não possui | Leitura ao vivo de **Waze / Google Maps** (`RemoteViews` + tela) e **RadarBot** |
| **RadarBot sem distração** | Oferta manual | **`RadarDismissService`** fecha automaticamente a tela inicial de assinatura (`RCPaywallActivity`) |
| **Player & Letras** | Básico | Capa real, **Retomada Inteligente em 2º plano** no Play e no boot (Apple Music, Amazon Music, YT Music, Spotify, YouTube), **Letra Sincronizada** casada por duração real (`LRCLIB.net`) + ajuste fino `−0.5s`/`+0.5s` e modo **Vídeo no slot** |
| **Turbo RAM** | Não possui | **Medidor de RAM livre + limpeza 1 toque** (v3.8: no painel Apps, fora da topbar) |
| **Áudio / ZLink** | Manual | `com.android.musicfx` desativado (áudio flat; EQ na central) e preservação do ZLink OEM `xiaoqiang` (`v5.2.30`) |

## Estrutura do Projeto v3

- [`dist/APM888-Launcher-v3.apk`](dist/APM888-Launcher-v3.apk) — APK **v3.7.5** compilado, alinhado (`zipalign`) e assinado (v1+v2), pronto para Android 9.
- [`app/`](app/) — Código-fonte Android nativo (`MainActivity.java`, `DockOverlayService.java`, `MediaBridgeService.java`, `RadarDismissService.java`, `LyricsFetcher.java`, `AndroidManifest.xml`).
- [`scripts/instalar-v3-apm888.sh`](scripts/instalar-v3-apm888.sh) — **Instalador 100% automático** para macOS/Linux (Debloat Seguro + Instalação + Permissões + Freeform + Acessibilidade preservando `TinkerCore` + Home padrão + ART `speed-profile`).
- [`scripts/instalar-v3-apm888.bat`](scripts/instalar-v3-apm888.bat) — Instalador automático para Windows.
- [`scripts/reverter-v3-apm888.sh`](scripts/reverter-v3-apm888.sh) — Script de reversão total (restaura pacotes, acessibilidade OEM `TinkerCore` e `Launcher3`).
- [`scripts/build-apk.sh`](scripts/build-apk.sh) — Script de recompilação nativa do APK (sem Gradle).
- [`simulador/simulador-home-7pol-v3.html`](simulador/simulador-home-7pol-v3.html) — Simulador interativo fiel à tela 7" (`1024×600`).

## Como Instalar na APM888 (1 Comando)

### Via Wi-Fi (ADB)
```bash
./otimizacao-central-android-v3/scripts/instalar-v3-apm888.sh 192.168.0.125:5555
```

### Via Cabo USB
```bash
./otimizacao-central-android-v3/scripts/instalar-v3-apm888.sh
```

### Para Reverter Tudo (100% Seguro)
```bash
./otimizacao-central-android-v3/scripts/reverter-v3-apm888.sh 192.168.0.125:5555
```

## O que é Preservado vs. Desativado

- **100% Preservados:** Waze, RadarBot, Apple Music, Amazon Music, YouTube, YouTube Music, Spotify, ZLink OEM (`v5.2.30`), Google App, Google Play Store & Play Services, 4G Claro, GPS, Bluetooth, middleware `com.applepie.*` / `com.tinker.*`, Chrome/WebView e `Launcher3` (fallback de segurança).
- **Desativados (reversível via `pm enable`):** Equalizador interno `com.android.musicfx`, telemetria/debug Qualcomm (`telemetry`, `perfdump`, `wfd`, `embms`, `poweroffalarm`), serviços de impressão, protetores de tela, papéis de parede animados e backups AOSP.
- **Aviso sobre o ZLink:** Não atualize o ZLink via lojas de terceiros (como Uptodown), pois APKs genéricos (ex.: `QUZHIDA-WLA`) quebram a licença MFI da placa `xiaoqiang`. O APK oficial de fábrica fica em `/system/third-app/zlink5-xiaoqiang-release-v5.2.30-a352fc33_jg.apk`.
