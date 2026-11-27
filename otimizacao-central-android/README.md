# Otimização Central Android — APM888 (v2)

Projeto dedicado à otimização completa de **Streaming Boxes / CarPlay AI Boxes Android** para centrais multimídia automotivas de **7 polegadas**, com foco no hardware **APM888 (4 GB RAM / Android 9, builds de 2022)** rodando aplicativos nativos diretamente na tela.

## Estrutura do Projeto

- [`docs/guia-completo-apm888-v2.md`](docs/guia-completo-apm888-v2.md) — Guia técnico passo a passo: firmware, debloat, launchers 100% gratuitas, áudio/EQ, Chip Claro 4G, Waze + RadarBot e YouTube Premium (online e offline).
- [`docs/projetos-github-e-launchers.md`](docs/projetos-github-e-launchers.md) — Pesquisa dos melhores projetos open-source no GitHub e comparativo de launchers gratuitas vs. pagas.
- [`scripts/otimizar-apm888-v2.sh`](scripts/otimizar-apm888-v2.sh) — Script de otimização via ADB para Linux/macOS.
- [`scripts/otimizar-apm888-v2.bat`](scripts/otimizar-apm888-v2.bat) — Script de otimização via ADB para Windows.
- [`simulador/simulador-home-7pol-v2.html`](simulador/simulador-home-7pol-v2.html) — Simulador interativo da tela Home de 7 polegadas (com capa do álbum do Apple Music, botão de tela cheia, atalho lateral customizável, Waze + RadarBot, YouTube Premium Online/Offline e App Drawer).

## Resumo do Perfil de Uso (APM888 v2)

| Componente | Configuração Adotada |
| :--- | :--- |
| **Hardware** | CarPlay AI Box **APM888** (4 GB RAM, Android 9, build meados de 2022) |
| **Tela** | Central multimídia automotiva de **7 polegadas** (landscape 16:9) |
| **Launcher** | **100% Gratuita** — DUDU Launcher Global / CarCar Launcher / Kesh Car Launcher (open-source) |
| **Navegação + Alertas** | **Waze** + **RadarBot** simultâneos (modo segundo plano + overlay sem kill de RAM) |
| **Música** | **Apple Music** (widget com capa do álbum na Home + botão dedicado em tela cheia) |
| **Áudio / Equalização** | Equalizador da Box **DESATIVADO** (áudio flat) — equalização feita exclusivamente na central do carro |
| **Vídeos** | **YouTube Premium** (online no 4G Claro + downloads offline em 720p quando sem sinal) |
| **Conectividade** | Chip 4G da operadora **Claro** inserido na própria Box |
| **Atalho Lateral Extra** | Slot customizável na dock esquerda para qualquer app escolhido pelo motorista |
| **Todos os Apps** | Botão fixo **App Drawer** na base da dock lateral esquerda |
