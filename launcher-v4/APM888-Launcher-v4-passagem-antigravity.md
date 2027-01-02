# APM888 Launcher v4 — passagem (Antigravity)

## v4.2.2 (01/01/2027) — radar/rota/limite atualizando em segundo plano (Waze e Maps)
- Pacote `com.apm888.launcher.v4`, versionCode 422, versionName 4.2.2.
- Problema dele: informacoes de radar, rota/manobra e limites errados;
  so funcionavam ao tirar o Waze do segundo plano. Vale igual pro Maps.
- Causa: acessibilidade so recebia eventos do app em primeiro plano e
  TTLs longos (rota 10 min, limite 15 min, radar sem expiracao)
  mostravam dado velho como atual.
- Correcao:
  - `NavAccessibilityService`: varredura periodica (2 s) de TODAS as
    janelas (`getWindows`) lendo Waze/Maps/RadarBot onde a janela
    estiver (primeiro plano, janela livre, PiP, atras da home);
    config ganhou `typeWindowsChanged`. Alerta de radar da tela do
    Waze apaga em varredura fresca sem alerta.
  - `MediaBridgeService`: polling leve (4 s) das notificacoes ativas
    (Maps manobra/distancia e RadarBot alerta/limite atualizam em
    segundo plano), dedupe por `postTime`+fonte: notificacao antiga
    identica nao renova timestamp.
  - TTLs curtos no `State`: rota 2 min, limite 3 min, radar 90 s;
    card de navegacao mostra idade do dado quando >15 s.
- Build OK (57 KB). Instalacao pendente se a box nao responder no ADB:
  `adb install -r`, readback 422/4.2.2, testar com Waze/Maps em
  segundo plano e home na frente (logs `NAV_CAPTURE`/`LIMIT_CAPTURE`,
  card atualizando sem trazer o app pra frente), screenshot real.

## v4.2.1 (01/01/2027) — limites de velocidade com fundo preto
- Pacote `com.apm888.launcher.v4`, versionCode 421, versionName 4.2.1.
- Pedido dele: "Limites de velocidade com fundo preto". Mini-card do
  limite (ao lado da velocidade, acima do km/h) e placa circular do
  card Radar: fundo preto, borda vermelha mantida, número branco;
  acima do limite, número vermelho vivo. Sem limite: "--" discreto.
- Acumula a v4.2.0 (manobra via acessibilidade, botão flutuante "Ed"
  um toque = home, limite lido da tela Waze/RadarBot persistido
  15 min, fonte dos radares Waze/RadarBot configurável).
- Não instalada: box offline (última confirmada nela: v4.1.8/418).
  Ao conectar: `adb install -r`, overlay allow, habilitar
  NavAccessibilityService preservando existentes, screenshot real.

## v4.1.9 (01/01/2027) — manobra via acessibilidade

- Pacote `com.apm888.launcher.v4`, versionCode 419, versionName 4.1.9.
- GitHub: branch `launcher-v4-preto`, commit
  `53c1065d1f5b3ccc19a9d3efdf4b66a16a1662f0`
  (repo `ediduarte-source/Otimizacao-streaming-Box-Android`).
- Drive (pasta APM888 Launcher): `APM888-Launcher-v4.1.9.apk`.

### O que mudou
A notificação do Waze só diz "Ativo. Toque para abrir" (sem manobra).
Novo `NavAccessibilityService` (porte da v3
`RadarDismissService.captureActiveNavRoute/traverseNav` + `externalNav`
TTL do `MediaBridgeService` v3):

- Config `res/xml/nav_accessibility_config.xml`: só
  `com.waze`/`com.google.android.apps.maps`, eventos de janela/conteúdo,
  `canRetrieveWindowContent=true`, `canPerformGestures=false`
  (somente leitura, sem toques).
- Captura com Waze/Maps em primeiro plano (throttle 1,2 s + revarredura
  0,9 s após troca de janela): distância (ex.: 300 m), manobra/via
  (texto ou contentDescription da seta; via por viewId) e ETA/chegada.
  Exige evidência de rota (manobra/via + distância ou ETA); rua atual
  sozinha não vira manobra.
- `State.pushExternalNav(...)` com TTL de 10 min
  (`EXTERNAL_NAV_TTL_MS`); expira no `tickNav` e volta ao
  "Sem rota ativa" honesto. Notificação idle do Waze não apaga captura
  fresca; remover a notificação de navegação limpa (semântica v3).
- Card Navegação: seta ← (esquerda) / → (direita) / ↑ (em frente)
  (↩ retorno, ⟳ rotatória), manobra/via, distância • ETA/chegada.
- Logs: tag `APM888-NavA11y` — `NAV_A11Y_CONNECTED`, `NAV_CAPTURE ...`,
  `NAV_SCAN_NO_ROUTE ...` (throttle 30 s).

### Habilitar o serviço (preservando os existentes)
```sh
cur=$(settings get secure enabled_accessibility_services)
# acrescentar sem remover tinker/v3 RadarDismiss:
settings put secure enabled_accessibility_services \
  "$cur:com.apm888.launcher.v4/com.apm888.launcher.v4.NavAccessibilityService"
settings put secure accessibility_enabled 1
```

### Build
`scripts/build-apk.sh` (toolchain irmã `../toolchain`, sem Gradle) →
`dist/APM888-Launcher-v4.apk`, termina com `BUILD OK`.

### Estado na box (01/01/2027 ~16:23 -03)
Build OK e APK no Drive/GitHub, mas a **instalação ficou pendente**: a box
estava em v4.1.8/418 (HOME, serviços de acessibilidade = tinker + v3
RadarDismiss) e caiu do ADB/Tailscale durante o `install -r`
(~16:06 -03, device offline; túnel local 15555 de pé, ~17 min de
retentativas sem resposta — provável perda de rede dirigindo).
Não foi aberto Waze nem forçada rota. Ao reconectar:
1. `adb install -r APM888-Launcher-v4.1.9.apk` (ou push + `pm install -r`)
2. Habilitar o serviço preservando os existentes (comando acima)
3. Readback: versão 419/4.1.9, `enabled_accessibility_services` com os 3,
   log `NAV_A11Y_CONNECTED`, screenshot `home-v419-full.png`
4. Com rota real no Waze/Maps: log `NAV_CAPTURE` e card com
   seta/distância/ETA; sem rota, card honesto "Sem rota ativa".

## v4.3.0 (430) — Base offline Pardal
- Fontes separadas nas Configurações: radares e limite, cada uma Base offline/Waze/RadarBot/Google Maps. Padrão: Base offline.
- PardalDb baixa pacote(s) da UF atual/vizinhas (bbox+0,6°), confere sha256 do zip e dos CSV, importa radares+trechos de limite p/ SQLite local, troca atômica. Verificação 1x/dia ao conectar/abrir; botão nas Configurações força.
- Radar à frente por distância/rumo/sentido; limite pelo trecho próximo+rumo; estimado marcado "LIMITE EST." e ignorável nas Configurações.
- Atribuição ODbL nas Configurações. APK dist/APM888-Launcher-v4.3.0.apk. Instalação/teste real pendentes se box offline.
