# Echo Launcher

Launcher personalizado para o **Echo Show 5 (2ª geração, 2021)** com LineageOS.
Layout feito para a tela de 960×480 em paisagem.

## O que tem na versão 1.0

- Relógio grande e data em português, tema escuro
- Aba **Favoritos**: só os apps que você fixou
- Aba **Todos os apps**: lista completa, em ordem alfabética
- **Toque e segure** um app para fixar ou tirar dos favoritos
- Tela cheia (sem barras do sistema) e tela sempre ligada
- Botão de engrenagem que abre as Configurações do Android
- O "voltar" não sai do launcher

## 1. Compilar o APK

### Opção A: Android Studio (no PC)

1. Instale o [Android Studio](https://developer.android.com/studio).
2. *File → Open* e escolha a pasta `EchoLauncher`.
3. Espere o Gradle sincronizar (na primeira vez ele baixa as dependências).
   Se ele sugerir atualizar o plugin do Android Gradle, pode aceitar.
4. *Build → Build App Bundle(s) / APK(s) → Build APK(s)*.
5. O APK fica em `app/build/outputs/apk/debug/app-debug.apk`.

Pelo terminal, dentro da pasta, também funciona:

```
gradlew assembleDebug        (Windows)
./gradlew assembleDebug      (Linux/Mac)
```

### Opção B: GitHub, sem instalar nada

1. Crie um repositório no GitHub e envie esta pasta inteira (inclusive a pasta oculta `.github`).
2. Abra a aba **Actions**. O workflow "Compilar APK" roda sozinho a cada envio.
3. Quando terminar (~3 min), baixe o arquivo **EchoLauncher-apk** no fim da página da execução.
   Ele vem como .zip, e o APK está dentro.

## 2. Instalar no Echo

Com o Echo conectado por USB (ou adb por rede) e a depuração ativada:

```
adb install -r app-debug.apk
```

## 3. Definir como tela inicial

Aperte o botão Home: o Android vai perguntar qual launcher usar. Escolha **Echo Launcher** e depois **Sempre**.

Ou force pelo adb:

```
adb shell cmd package set-home-activity com.joao.echolauncher/.MainActivity
```

### (Opcional) Desativar o launcher do Lineage

Só faça isso depois de confirmar que o Echo Launcher está funcionando:

```
adb shell pm disable-user --user 0 com.android.launcher3
```

Para reativar o original, se precisar:

```
adb shell pm enable com.android.launcher3
```

## Estrutura do projeto

```
app/src/main/
├── AndroidManifest.xml                 → declara o app como HOME (launcher)
├── java/com/joao/echolauncher/
│   └── MainActivity.kt                 → toda a lógica
└── res/
    ├── layout/activity_main.xml        → tela (relógio à esquerda, grade à direita)
    ├── layout/item_app.xml             → cada ícone da grade
    └── values/                         → textos, cores e tema
```

Para mudar o número de colunas, altere `android:numColumns` em `activity_main.xml`.
Para mudar as cores, edite `res/values/colors.xml`.
