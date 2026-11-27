# Projetos Open-Source (GitHub) e Comparativo de Launchers Gratuitas

Pesquisa consolidada dos melhores projetos open-source no GitHub e soluções gratuitas da comunidade (XDA / Reddit `r/Androidheadunits`) para otimização e personalização de centrais multimídia Android e Streaming Boxes (AI Boxes).

---

## 1. Melhores Projetos no GitHub para Centrais Multimídia Android

| Projeto (GitHub) | Categoria | Destaques Técnicos | Por que é relevante para a APM888 (7") |
| :--- | :--- | :--- | :--- |
| **[`seijikohara/femto-car-launcher`](https://github.com/seijikohara/femto-car-launcher)** | Car Launcher Open-Source | Desenvolvido especificamente para **AI Boxes** e Head Units, em Kotlin/Jetpack Compose com Material You e MapLibre/OSM. | Arquitetura moderna pensada para AI Boxes com controle de mídia e layout limpo. |
| **[`Kesh-2k/kesh-car-launcher`](https://github.com/Kesh-2k/kesh-car-launcher)** | Car Launcher Open-Source | Ultra leve, focado em telas de 7" (1280×720 / 800×480), exibe mapa, música, clima e apps em uma única tela sem travamentos. | Ideal para hardware com 4 GB de RAM onde launchers pesados engasgam. |
| **[`dw2lam/openlauncher`](https://github.com/dw2lam/openlauncher)** | Car Launcher Open-Source | Launcher **offline-first** para centrais automotivas. | Funciona perfeitamente em áreas sem cobertura 4G. |
| **[`metehankaygsz/dashline`](https://github.com/metehankaygsz/dashline)** | Car Launcher Minimalista | Relógio, clima, controles de mídia e atalhos rápidos. Sem dependência pesada de Google Play Services. | Consumo mínimo de RAM/CPU; excelente referência de ergonomia para telas de 7". |
| **[`simonediberardino/DIB-Car-Launcher-Android`](https://github.com/simonediberardino/DIB-Car-Launcher-Android)** | Car Launcher Open-Source | Suite automotiva completa com widgets de mídia, navegação e telemetria. | Boa base de ideias para integração de widgets e atalhos de motorista. |
| **[`Universal-Debloater-Alliance/universal-android-debloater-next-generation`](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation)** | Debloat / Otimização ADB | Remove apps de sistema e serviços chineses inúteis via ADB sem precisar de root. | Essencial na APM888 para liberar RAM para Waze + RadarBot + Apple Music. |

---

## 2. AGAMA / ABLauncher é paga? Quais as melhores alternativas 100% GRATUITAS?

**Sim.** A **AGAMA Car Launcher** (frequentemente referida como ABLauncher / Altergames Car Launcher) oferece apenas um **período de teste de 30 dias**; após esse prazo, exige compra de licença vitalícia.

Como o objetivo é manter o projeto **100% gratuito (Free)**, estas são as 3 melhores recomendações para a APM888 (Android 9, 4 GB RAM, tela de 7"):

| Launcher | Custo | Compatível Android 9? | Capa do Álbum (Apple Music) | Dock Lateral + Customização | Recomendação |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **DUDU Launcher Global** (XDA / Fórum DUDUAuto) | **100% Gratuita** | Sim (Android 9+) | Sim (via Notification Listener) | Sim — dock configurável, widgets redimensionáveis, tema dia/noite | **#1 Escolha Principal** (mais completa e fluida) |
| **CarCar Launcher** (Comunidade / Telegram oficial) | **100% Gratuita** | Sim (Android 9+) | Sim (card estilo CarPlay) | Sim — visual idêntico ao Apple CarPlay com dock lateral fixa | **#2 Escolha** (melhor visual CarPlay em 7") |
| **Kesh Car Launcher / Femto** (GitHub) | **100% Gratuita (Open-Source)** | Sim | Sim (MediaSession) | Layout limpo e super leve | **#3 Escolha** (máxima leveza e código aberto) |
| ~~AGAMA Car Launcher~~ | Paga após 30 dias | Sim | Sim | Sim | **Descartada** (paga) |

---

## 3. Sugestões Extras para a Tela Home de 7" (Baseadas nos Projetos Pesquisados)

1. **Dock Lateral Esquerda (lado do motorista no Brasil):** Reduz o alcance do braço e evita desviar a atenção da via. Contém 6 botões grandes de fácil toque:
   - **Home** (Dashboard)
   - **Waze** (Navegação em tela cheia + RadarBot em overlay)
   - **Apple Music** (Botão dedicado em tela cheia)
   - **YouTube** (Premium Online/Offline)
   - **Atalho Customizável** (o motorista define o app desejado, ex.: RadarBot, Maps, Telefone, WhatsApp)
   - **Todos os Apps (App Drawer)** (grade completa dos aplicativos instalados)
2. **Card de Mídia com Capa do Álbum (Apple Music):** Exibe a arte do álbum, título, artista, barra de progresso, botões grandes (Anterior / Play-Pause / Próxima) e botão direto para abrir o Apple Music em tela cheia.
3. **Widget de Navegação + Badge de RadarBot Ativo:** Mostra o resumo do trajeto/próxima manobra no Waze e um selo de status confirmando que o **RadarBot** está ativo em segundo plano (com alerta de velocidade/radar).
4. **Barra de Status Inteligente:** Relógio grande, intensidade do **4G Claro** (indicando visualmente quando está Online ou Offline — facilitando saber quando ir para os vídeos baixados do YouTube Premium), status do GPS e alternância rápida **Dia / Noite**.
5. **Alvos de Toque Automotivos:** Botões com altura mínima de 48–56 dp e alto contraste, inspirados no `dashline` e `CarCar Launcher`, evitando toques acidentais com o carro em movimento.
