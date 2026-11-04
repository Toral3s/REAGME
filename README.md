<div align="center">

<img src="app/src/main/res/drawable-nodpi/reagme_logo.png" alt="Logo do REAGME" width="120" />

# REAGME

**Leitor de PDF nativo para Android, com biblioteca, grupos e leitura em voz alta.**

![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-nativo-7F52FF?logo=kotlin&logoColor=white)
![Licença](https://img.shields.io/badge/licen%C3%A7a-MIT-blue)
![Sem internet](https://img.shields.io/badge/internet-n%C3%A3o%20usa-success)

</div>

---

## Sobre

O REAGME é um app Android feito em Kotlin, sem WebView e sem internet. Você adiciona seus PDFs,
organiza em grupos e lê do seu jeito: tocando para trocar de página ou rolando para baixo.
Também lê o texto em voz alta.

## Recursos

- **Página inicial** com os 5 PDFs mais recentes, mostrados com a capa (primeira página) e rolagem horizontal.
- **Biblioteca** com todos os PDFs e **grupos** com nome personalizado. Um PDF pode estar em vários grupos.
- **Dois jeitos de ler**
  - **Tocar:** uma página por vez, toque nas laterais ou deslize.
  - **Rolar:** todas as páginas em sequência, só rolar para baixo.
- **Zoom** por pinça, toque duplo ou botões, mantido ao trocar de página.
- **Modo texto** com tamanho de letra ajustável.
- **Leitura em voz alta** com escolha de voz e velocidade, e destaque da palavra lida.
- **Tema escuro** e **lembra a última página** de cada PDF.
- **Armazenamento à sua escolha:** os PDFs são copiados para a pasta que você escolher, ou para `Documentos/REAGME`.

## Privacidade

O app **não tem permissão de internet**: nada sai do seu celular. Os PDFs ficam na pasta escolhida
e o índice da biblioteca fica só dentro do app.

## Instalação

### Baixar o app
1. Abra a aba **[Releases](../../releases)** e baixe o arquivo `.apk` mais recente.
2. Abra o arquivo no celular e permita a instalação de apps desconhecidos quando o Android pedir.
3. Se o Google Play Protect avisar, toque em **Instalar mesmo assim** (o app não está na Play Store).

Requisito: Android 8.0 (API 26) ou mais novo.

### Compilar o código
1. Instale o [Android Studio](https://developer.android.com/studio).
2. Abra a pasta do projeto e, em **Settings → Build Tools → Gradle**, use o **Gradle JDK 17 a 21**.
3. Rode **Sync Project with Gradle Files** e clique em **Run** com o celular conectado.

Para gerar o APK: **Build → Build Bundle(s) / APK(s) → Build APK(s)**.

## Permissões

| Android | Pasta padrão `Documentos/REAGME` | Pasta escolhida pelo usuário |
|---|---|---|
| 10 ou mais novo | grava sem pedir permissão | permissão dada no seletor de pastas |
| 8 e 9 | o app pede permissão de armazenamento | permissão dada no seletor de pastas |

Se a permissão for negada, o app explica o motivo e oferece **tentar novamente**, **abrir as configurações**
ou usar a pasta padrão.

## Estrutura

```
app/src/main/java/com/leitorpdf/mobile/
├── HomeActivity.kt       página inicial
├── LibraryActivity.kt    biblioteca e grupos
├── MainActivity.kt       tela de leitura
├── BaseActivity.kt       pasta, permissões e adicionar PDFs
├── StorageManager.kt     salva os PDFs na pasta escolhida ou em Documentos/REAGME
├── Library.kt            índice de PDFs e grupos
├── Covers.kt             capas com cache
├── Adapters.kt           listas horizontais de capas
├── ScrollPagesView.kt    modo rolar, com zoom
├── PageImageView.kt      modo tocar, com zoom
├── PdfSource.kt          abre o PDF, desenha páginas e lê o texto
├── TtsController.kt      leitura em voz alta
└── PageText.kt · Prefs.kt
```

## Tecnologias

Kotlin · Android SDK (`PdfRenderer`, `TextToSpeech`, Storage Access Framework, `MediaStore`) ·
RecyclerView · [pdfbox-android](https://github.com/TomRoush/PdfBox-Android) (extração de texto)

## Limitações

- A biblioteca é um índice do app: se você limpar os dados do app, os PDFs continuam na pasta, mas precisam ser adicionados de novo.
- PDFs com senha ficam sem capa até serem abertos.
- A voz não continua com o app em segundo plano.
- Só Android.

## Contribuindo

Ideias e correções são bem-vindas: abra uma **Issue** ou um **Pull Request**.

## Licença

Distribuído sob a licença MIT. Veja o arquivo [LICENSE](LICENSE).
