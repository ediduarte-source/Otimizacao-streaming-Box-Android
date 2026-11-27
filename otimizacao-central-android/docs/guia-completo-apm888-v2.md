# Guia Completo de Otimização — Streaming Box APM888 (v2)

Este guia cobre todas as etapas práticas para extrair o máximo de desempenho, estabilidade e usabilidade da sua **Streaming Box APM888 (4 GB RAM, Android 9, build de meados de 2022)** em uma **central multimídia de 7 polegadas**.

---

## 1. É possível instalar um Android mais recente na APM888? Recomenda?

**Resposta curta: Não é possível oficialmente e NÃO é recomendado.**

### Por quê?
- A placa **APM888** (família *ApplePie Mini 2.0 / UX999 / Picasou*) utiliza kernel e drivers proprietários compilados exclusivamente para o **Android 9**, responsáveis por emular o protocolo Apple CarPlay via USB para projetar vídeo, áudio e toque na tela original do carro.
- O bootloader é travado para ROMs genéricas (GSIs). Tentar flashear firmware de caixas mais novas (Android 11/12/13) quase sempre resulta em **brick** (tela preta), perda de áudio, falha no chip 4G ou travamento do touch.
- Além disso, com **4 GB de RAM**, o Android 9 bem otimizado e limpo (com debloat) consome menos memória que o Android 12/13, sobrando mais RAM livre para **Waze + RadarBot + Apple Music** rodarem simultaneamente.

### O que fazer então?
1. **Atualize apenas para a build oficial mais recente/estável da própria APM888** (ex.: builds finais de 2022/2023 da linha `APM888-EAU`, mantendo a versão compatível com o seu hardware).
2. **Aplique o debloat e os ajustes de desempenho via ADB** (scripts inclusos neste projeto).

---

## 2. Atualização Segura do Firmware da APM888

> [!CAUTION]
> Nunca desligue o carro nem desconecte a APM888 da porta USB durante a atualização do firmware.

1. Formate um cartão **microSD** (de 8 GB a 32 GB) em **FAT32**.
2. Copie o arquivo oficial `APM888.zip` (ou `update.zip`, conforme instrução da build) para a **raiz** do cartão microSD, **sem descompactar**.
3. Insira o cartão na APM888 e conecte-a no carro com a ignição ligada (ou motor ligado para evitar corte de energia).
4. Aguarde o pop-up de atualização na tela e toque em **Atualizar (Update)** — marque a opção de limpar dados/cache apenas se quiser instalação limpa.
5. O processo leva de **3 a 6 minutos** e a box reiniciará sozinha. Só remova o microSD após voltar à tela inicial.

---

## 3. Launcher 100% Gratuita e Configuração da Tela Home (7")

Como a AGAMA/ABLauncher exige licença paga após 30 dias, recomendamos:

### Opção Principal: **DUDU Launcher Global** (Gratuita)
1. Instale o APK oficial da **DUDU Launcher Global** (versão *Private Signature* ou *Qualcomm*, compatível com Android 9).
2. Defina como Launcher padrão: **Configurações → Apps → Apps padrão → App de início → DUDU Launcher**.
3. **Ative a Capa do Álbum do Apple Music:**
   - Vá em **Configurações → Apps e notificações → Acesso especial → Acesso a notificações** e habilite a permissão para a launcher.
   - No widget de música da tela Home, selecione **Apple Music** como player padrão — assim a **capa do álbum**, título, artista e controles aparecem automaticamente.
4. **Configure a Dock Lateral Esquerda (6 botões):**
   - `Home` (tela inicial)
   - `Waze` (navegação)
   - `Apple Music` (abre o Apple Music em tela cheia)
   - `YouTube` (YouTube Premium)
   - `Atalho Customizável` (adicione o app que desejar: RadarBot, Google Maps, Telefone, etc.)
   - `Todos os Apps` (App Drawer)

### Como acessar todos os apps instalados?
- **Toque único:** No ícone **Todos os Apps (grade 3×3 / ⊞)** fixo na parte inferior da barra lateral esquerda.
- **Atalho alternativo:** Deslizar de baixo para cima na tela Home (quando habilitado na DUDU / CarCar Launcher).

---

## 4. Áudio, Apple Music e Equalizador

- **Equalizador da Box:** Mantenha **DESATIVADO** (em *Flat* / *Off*). Nas placas APM888, o equalizador interno aplica ganho digital excessivo e gera distorção harmônica. Toda a equalização deve permanecer **exclusivamente na central multimídia do carro**.
- **Configuração ideal do Apple Music na APM888:**
  - *Qualidade do Áudio → Streaming por Dados Celulares:* **Alta Qualidade (AAC 256 kbps)** (excelente fidelidade no carro sem travar no 4G da Claro).
  - *Dolby Atmos:* **Desativado** (evita quedas de volume e processamento extra na CPU da box).
  - *Verificação de Som (Sound Check):* **Ativado** (mantém o volume uniforme entre faixas).

---

## 5. Waze + RadarBot Rodando Juntos (Sem Travamentos)

Para o Android 9 da APM888 não encerrar o RadarBot enquanto o Waze e o Apple Music estão abertos:

1. **Whitelist de Bateria (incluso no script ADB):**
   - Configurações → Bateria → Otimização de bateria → **Não otimizar** para `Waze`, `RadarBot` e `Apple Music`.
2. **Modo de Exibição do RadarBot:**
   - Abra o RadarBot → Configurações → **Modo em segundo plano: Ativado** + **Widget flutuante (sobrepor a outros apps): Ativado**.
   - Posicione o pequeno widget do RadarBot no canto superior direito da tela de 7" sobre o Waze.
3. **Foco de Áudio (não pausar o Apple Music):**
   - No RadarBot → Configurações de Som → habilite **Reduzir volume da música (Audio Ducking)** em vez de pausar a mídia.
4. **Economia de RAM no Waze:**
   - Desative alertas visuais desnecessários (ex.: outros motoristas Wazers no mapa) para manter a renderização fluida em 7".

---

## 6. YouTube Premium (Online no 4G Claro + Vídeos Offline)

Use o **aplicativo oficial do YouTube** (essencial para sincronizar downloads oficiais do YouTube Premium):

1. **Configuração para uso Online (4G Claro):**
   - Configurações → Preferências de qualidade de vídeo → Em redes móveis: **Economia de dados** ou **Automática (480p/720p)** — em uma tela de 7", 720p já entrega nitidez máxima sem consumir a franquia à toa.
2. **Configuração para uso Offline (sem internet):**
   - Configurações → Downloads → Qualidade de download: **Alta (720p)** ou **Média (360p/480p)** se quiser armazenar muitos vídeos.
   - Ative **Fazer download somente por Wi-Fi** (baixe em casa ou roteando Wi-Fi).
   - Ative **Downloads inteligentes** (opcional) se quiser recomendações baixadas automaticamente.
   - Quando ficar sem sinal da Claro na estrada, basta abrir o YouTube → aba **Biblioteca / Downloads** e assistir sem interrupções (ou ouvir em segundo plano graças ao YouTube Premium).

---

## 7. Chip 4G da Operadora Claro

- **APN recomendada:** `java.claro.com.br` (Protocolo APN: IPv4/IPv6).
- **Tipo de rede preferencial:** `4G / LTE` (evita oscilações constantes para 3G).
- **Economia de dados e CPU:**
  - Play Store → Configurações → **Atualizar apps automaticamente: Somente por Wi-Fi**.
  - Desative sincronização automática de contas/fotos/backup do Google na box (a box é para o carro, não precisa baixar fotos do Google Fotos pelo 4G).

---

## 8. Executando o Script de Otimização ADB (v2)

1. Ative a **Depuração USB** na APM888 (*Configurações → Sobre → tocar 7x em Número da versão → Opções do desenvolvedor → Depuração USB*).
2. Conecte a box ao PC (ou via ADB Wi-Fi na mesma rede).
3. Execute:
   - **Windows:** `scripts\otimizar-apm888-v2.bat`
   - **Linux / macOS:** `chmod +x scripts/otimizar-apm888-v2.sh && ./scripts/otimizar-apm888-v2.sh`
