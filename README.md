# Echo Launcher

Launcher personalizado para o **Echo Show 5 (2ª geração, "cronos")** com LineageOS 18.1 (Android 11, 32 bits, 1 GB de RAM).
Layout feito para a tela de 960×480 em paisagem.

## Versão 4.0.1

- Tela inicial, Deck e foco ajustados ao tamanho real da tela do Echo: o clima não fica mais atrás do cartão Casa e a música não fica embaixo da barra

## Versão 4.0.0 — modelo 4 e Deck do PC

- Visual claro do celular (modelo 4): papel de parede da F1 clareado, relógio e clima grandes, música com linha fina, cartões brancos da Casa e do PC, barra de vidro embaixo (Casa, Deck do PC, Timer, Alarme, lua)
- **Deck do PC**: página ao lado (deslize para a esquerda, ou toque no cartão PC / no botão da barra). Fala com o PC Deck do Zorin (porta 8771): acha o PC sozinho na rede, pareia com o código de 6 dígitos e mostra os blocos das abas Estudo, Dev e Sistema
- **Foco do estudo**: quando um bloco começa no planner (ou pelo Deck), a tela de foco aparece com o tempo, Pausar/Continuar, +5 min e Concluir
- O calendário do mês e o card grande do clima saíram da tela inicial; o modo noturno continua preto e vermelho
- `usesCleartextTraffic`: o Echo fala com o PC por http na rede de casa

## Versão 3.4.1

- Chance de chuva das próximas horas maior, em negrito e em vermelho

## Versão 3.4.0 — tema branco

- Visual novo para a tela antiga do Echo: fundo claro, cartões brancos com borda fina, letras pretas e detalhes em vermelho
- Relógio, temperatura do ar, despertadores e timer com letras mais grossas; risco vermelho ao lado da hora
- Ar, música, clima, timer, volume e alarme tocando seguem o mesmo tema
- O modo noturno (00h às 08h) continua preto e vermelho, para não clarear o quarto

## Versão 3.3.0 — despertadores pelo celular

- O `/status` traz `alarms` (id, hora, minuto, dias, texto dos dias, ligado) e `nextAlarm` (hora e "amanhã (ter)")
- `/alarm?add=HH:MM&days=M` cria; `id=N&time=HH:MM&days=M` muda; `id=N&enabled=1|0` liga/desliga; `id=N&delete=1` apaga (days: bit 0 = domingo; 0 = só uma vez)
- O chip de alarme da tela inicial se atualiza na hora quando o celular mexe

## Versão 3.2.1 — acender a tela pelo celular

- `/scene?name=wake` acende a tela (de madrugada, como um toque: mostra o dia por 20 s); `night_toggle` apaga se está acesa e acende se está apagada (toque longo no widget do S24)
- O `/status` traz `night` (tela apagada ou não)

## Versão 3.2.0 — casa pelo celular

- **Desligar o ar sozinho**: 4º quadrado no painel do ar ("Desligar"); cada toque troca: não → em 1 h → em 2 h → às 04:00 → às 06:00. Mostra a hora e o rodapé avisa "desliga sozinho às …". O Echo confere a cada 15 s; se o ar for desligado de outro jeito, o horário é esquecido
- **Timer do Echo pelo celular**: `/timer?start=10`, `add=1`, `cmd=pause|resume|toggle|cancel`; o `/status` traz `timer.state` (`idle`, `running`, `paused`), `left` e `total` em ms
- **Modo noturno pelo celular**: `/scene?name=night` apaga a tela (sem mexer no ar nem na música)
- **Senha do receptor**: todo pedido precisa de `dev=CÓDIGO` e `devname=NOME`. Um celular novo abre na tela do Echo o aviso "… quer controlar o Echo" (Permitir / Recusar; 30 s sem resposta = recusado). Sem permissão, a resposta vem com `"pairing": true`
  - Teste pelo PC: acrescente `&dev=pc&devname=PC` e toque em Permitir no Echo na primeira vez
  - Esquecer todos os celulares: `/pair?cmd=forget_all` (de um celular já permitido)
- `/ac?off=next|none|60|04:00` muda o desligar sozinho pelo celular; `ac.offAt` no `/status`

## Versão 3.1.6 — acabamento do "passar para o Echo"

- O pulo para o ponto da música lê a posição real e pula no máximo duas vezes (antes podia engasgar a música)
- Na busca pelo nome, a música só é aceita se o artista também bater (ex.: pedir Seu Jorge e vir Raimundos)

## Versão 3.1.5 — ajustes do "passar para o Echo"

- O launcher liga o player do Metrolist em segundo plano assim que o Echo liga (sem abrir tela) e mantém ele pronto; se cair, liga de novo sozinho
- Com o player do Metrolist recém-ligado, espera ele ficar pronto antes de pedir a música (antes tocava a fila antiga)
- O pulo para o ponto da música só acontece quando ela já está tocando, e é conferido (antes às vezes começava do início)
- A versão parecida só é aceita se o título bater com o pedido

## Versão 3.1.4 — passar a música do celular para o Echo

- `/music?play_song=1&id=CÓDIGO&title=...&artist=...&album=...&pos=MS`: o S24 manda a música que estava tocando nele
  - Com o código do YouTube toca a versão exata; sem ele, busca por título, artista e álbum (versão mais parecida)
  - Continua do mesmo ponto (`pos`) e inicia o rádio depois
  - `music.request.via` diz qual caminho foi usado: `codigo` ou `nome`

## Versão 3.1.3 — Tocar no Echo (música exata + rádio)

- `/music?play_url=LINK` toca no Metrolist, **em segundo plano**, a versão exata do link do YouTube Music
  - Descobre título e artista pelo próprio link (oEmbed do YouTube) e pede ao player `search/<título artista>/<código>`
  - Confere se o código que começou a tocar é o do link; se não, tenta mais uma vez; se ainda não, toca a versão mais parecida
  - Quando começa, inicia o **rádio** da música (a fila continua depois dela)
  - Se o player do Metrolist não estiver ativo, liga pelo MediaBrowser; em último caso abre o app e volta para a tela inicial
  - **Playlist e álbum** (links com `list=`): toca a lista inteira pelo player do Metrolist — álbum em ordem, playlist aleatória (`&shuffle=1` ou `&shuffle=0` muda isso); se o link vier de uma música dentro da lista, começa por ela
  - Andamento no `/status`, em `music.request.state`: `buscando`, `iniciando`, `tocando`, `outra_versao`, `tocando_lista`, `falhou`
- No Metrolist, **"Fila de rádio automática" precisa ficar desligada** (senão ele troca a música)
- Saíram os comandos de teste da 3.1.2 (`via=`, `play_search`, `play_uri`, `play_query`)

## Versão 3.1.2 — tocar pelo código e ar em tempo real

- Novo comando para tocar uma música do YouTube Music no Echo: `/music?play_url=LINK` ou `/music?play_id=CÓDIGO`
  - `via=session`: pede ao player do Metrolist, sem abrir tela; `via=link`: abre o link e aperta o play quando carregar; `via=auto` (padrão): tenta o player e, se não trocar em 4 s, vai pelo link
- O `/status` traz o código da música tocando (`music.id`)
- O Echo consulta o ar a cada 15 s, de dia e de noite, mesmo com outro app aberto: o que for feito pelo controle remoto aparece logo

## Versão 3.1.1 — receptor do Modo Casa

- O launcher passa a responder na rede de casa (porta 8765) para o launcher do S24: estado do ar e da música, e comandos (ligar o ar, temperatura, modo, dormir, turbo, tocar/pausar, próxima, volume, cenas)
- Anuncia-se na rede como "EchoCasa" (serviço `_echocasa._tcp`), então o celular acha o Echo sozinho, sem precisar fixar o IP
- "Tocar no Echo" vindo do celular: se o Echo já está na mesma música, só continua; senão pede ao app de música do Echo para procurar e tocar
- Teste rápido no PC (na mesma rede): `curl http://IP-DO-ECHO:8765/status`

## Versão 3.1.0 — Modo Casa

- Atalho **Casa** na barra de cima no lugar dos atalhos do ar e da luz, com o resumo de cada um (ar, luz, música)
- Cartão Casa: ar (liga/desliga, mais e menos), luz (em breve) e música (controles; "Celular" chega com o app do S24)
- Tocar num bloco abre o cartão completo (painel do ar ou cartão de música); o "X" volta para o cartão Casa
- Cenas: **Dormir** (ar no modo dormir, pausa a música e apaga a tela) e **Desligar tudo** (desliga o ar e pausa a música)
- Botão da lua no lugar do botão de apps: apaga a tela (modo noturno) até você tocar nela
- De madrugada (00h–08h), um toque mostra o dia por **20 s sem toques** (antes 10 s), com o aviso da contagem
- Apps: **deslize de baixo para cima** (tracinho no rodapé como dica)
- Com música tocando, o relógio pequeno ganhou botões redondos de alarme e timer (com o anel de progresso)

## Versão 3.0.8

- Assistente de voz removido (o Echo não aguentou o reconhecimento de voz no próprio aparelho); volta no futuro, com um servidor em casa
- Sem o botão do microfone, o atalho da luz ficou maior

## Versão 3.0.7 — fechamento da 3.0

- Velocidades do ar confirmadas no aparelho: auto, low, mid (média), high e strength (turbo); o Turbo volta à velocidade anterior
- Todos os testes do painel do ar aprovados no Echo

## Versão 3.0.6

- Timer em cartão: anel de progresso, ajuste ±1/±5 min, atalhos (5, 10, 15, 30 min, 1 hora) e Personalizado (horas e minutos)
- Pausar/Continuar, +1/+5 min e Cancelar; fechar o cartão não para o timer
- Na tela inicial, o botão do timer mostra a contagem com um anelzinho de progresso (⏸ quando pausado)

## Versão 3.0.5

- Alarme tocando em tela cheia, sem a barra do Android, com Soneca e Parar inteiros
- Alarmes e timer abrem como cartão por cima da tela inicial (toque fora fecha)
- Música abre como cartão: capa, barra de progresso arrastável, controles e volume; "Abrir app" leva ao Metrolist
- Tela de apps sem a barra do Android

## Versão 3.0.4

- Relógio do modo noturno com fonte mais grossa (mais fácil de ler de longe)

## Versão 3.0.3

- Painel do ar só com os 3 quadrados usados no dia a dia: Modo, Dormir e Turbo (maiores e com texto inteiro)

## Versão 3.0.2

- Quadrados do painel do ar refeitos: ícone e nome na mesma linha, valor embaixo, textos curtos (Frio, Silêncio, Sim/Não)

## Versão 3.0.1

- Painel do ar mais compacto: temperatura mais acima e centralizada, quadrados de opções inteiros na tela

## Versão 3.0

- Barra de cima nova: atalho do ar (toque abre o painel, botão redondo liga/desliga), atalho da luz (em breve), microfone (assistente na 3.1) e apps
- Painel do ar Elgin: temperatura (16–30°), modo, ventilação, dormir, turbo e oscilar, direto pela rede de casa (Tuya local, protocolo 3.3), sem nuvem
- A chave do ar fica só no Echo, fora do GitHub

Configurar o ar (uma vez, com o launcher já aberto no Echo):

```
adb push ~/tuya/devices.json /sdcard/Android/data/com.joao.echolauncher/files/devices.json
adb shell am force-stop com.joao.echolauncher
adb shell am start -n com.joao.echolauncher/.MainActivity
```

O `devices.json` é o arquivo gerado pelo `python3 -m tinytuya wizard`. Se o ar for removido e cadastrado de novo no Smart Life, a chave muda: rode o wizard de novo e repita o push. Reserve o IP do ar no roteador para ele não mudar.

## Versão 2.7

- Player grande (música tocando) sem o rótulo "Tocando agora": título, barra de tempo e botões cabem inteiros no card

## Versão 2.6

- Brilho automático pelo sensor de luz do Echo (fora do modo noturno): quarto escuro ≈ 10%, ambiente claro até 100%
- Com a permissão WRITE_SETTINGS (já liberada na 2.0), o brilho vale também para os outros apps

## Versão 2.5

- Novo layout (modelo B): relógio só com a hora, alarme e timer ao lado; calendário largo abaixo do relógio; música menor e clima grande à direita
- Clima animado: sol, nublado, chuva fraca, chuva forte com raios e noite limpa (as animações param no modo noturno)
- Chance de chuva nas próximas 5 horas e previsão de 6 dias
- Alerta de chuva chegando ("Chuva forte em 40 min"): borda azul pulsando, sem som

## Versão 2.4

- Painel de volume próprio (azul de dia, vermelho à noite) em qualquer app, no lugar do painel branco do sistema
- Controla a mídia e o volume do alarme; o botão do alto-falante silencia

Ativar o painel (uma vez):

```
adb shell settings put secure enabled_accessibility_services com.joao.echolauncher/com.joao.echolauncher.VolumeService
adb shell settings put secure accessibility_enabled 1
```

## Versão 2.3

- Alarme na tela inicial sem o seletor: borda azul quando ativo (toque longo liga/desliga)
- Timer com tempo personalizado (horas e minutos)

## Versão 2.2

- Widget de música sem o rótulo "YouTube Music", para os botões caberem

## Versão 2.1

- Botões do widget de música maiores
- Botão de timer ao lado do alarme, com contagem regressiva na tela
- Modo noturno um pouco menos escuro

## Versão 2.0

- **Tela do dia (tema azul-noite):** relógio, data, próximo alarme, clima de Ceres-GO, calendário e widget de música
- **Música tocando:** o player ocupa o lugar do relógio, e o relógio vira um widget pequeno
- **Modo noturno (00h às 08h):** fundo preto, texto vermelho e brilho no mínimo. Os widgets somem, menos o player quando há música tocando. Um toque na tela mostra a tela do dia por 10 segundos.
- **Alarmes:** lista, repetição por dia da semana, soneca de 10 min e timer rápido
- **Menu de apps:** todos os apps em ordem alfabética. Toque longo num app abre as informações dele.
- **Clima:** Open-Meteo (gratuito, sem chave), atualizado a cada 30 minutos

Ficam para as próximas versões: o assistente de IA e o controle da casa (Home Assistant).

## Compilar

Cada envio para o GitHub dispara o workflow **Compilar APK** (aba *Actions*).
O APK fica no artefato **EchoLauncher-apk**, no fim da página da execução.

## Instalar e configurar no Echo

```
adb install -r app-release.apk
adb shell cmd package set-home-activity com.joao.echolauncher/.MainActivity
```

### Permissões (na primeira vez e sempre que desinstalar o app)

Widget de música (acesso ao que está tocando):

```
adb shell cmd notification allow_listener com.joao.echolauncher/com.joao.echolauncher.MediaListener
```

Brilho automático no modo noturno:

```
adb shell appops set com.joao.echolauncher WRITE_SETTINGS allow
```

Sem a segunda permissão, o modo noturno funciona do mesmo jeito, mas o brilho só baixa enquanto o launcher estiver na tela.

### Tela sempre ligada

O Echo fica sempre na tomada, então a tela não precisa apagar:

```
adb shell settings put global stay_on_while_plugged_in 7
adb shell settings put system screen_off_timeout 2147483647
```

Para voltar ao normal (apagar depois de 1 minuto):

```
adb shell settings put global stay_on_while_plugged_in 0
adb shell settings put system screen_off_timeout 60000
```

### Ajuste de áudio do Echo (já feito)

A ROM limita a memória de áudio por app a 1 MB, o que impedia o Metrolist de tocar. O ajuste foi adicionar ao `/system/build.prop`:

```
ro.af.client_heap_size_kbyte=4096
```

O backup do arquivo original está em `build.prop.backup`, no PC.

## Estrutura

```
app/src/main/java/com/joao/echolauncher/
├── MainActivity.kt       → tela inicial (dia, música, noite)
├── Music.kt              → leitura do player que está tocando
├── Weather.kt            → previsão do tempo (Open-Meteo)
├── Alarms.kt             → alarmes: dados, armazenamento e agendamento
├── AlarmReceiver.kt      → disparo do alarme e reagendamento após reiniciar
├── AlarmRingActivity.kt  → tela do alarme tocando
├── AlarmsActivity.kt     → lista de alarmes e timer
└── AppsActivity.kt       → menu de apps
```

Horário do modo noturno: constante `NIGHT_END_HOUR` em `MainActivity.kt`.
Localização do clima: `LAT` e `LON` em `Weather.kt`.
