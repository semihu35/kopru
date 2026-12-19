# Köprü

[Türkçe](README.tr.md)

Köprü is an Android chat app for AI models that works with your own API keys. It was designed from the ground up for people who use a screen reader, and its interface is fully available in Turkish and English.

Developed by Semih Uzunoğlu.

## Download

Every build is published on the Releases page of this repository as an APK file. Download the newest `Kopru-<version>.apk` and install it. Android may ask you to allow installing apps from your browser or file manager the first time.

Requirements: Android 8.0 (API 26) or newer.

## Features

### Providers

- Built in: EVREN (its address comes filled in; it says clearly when the terms of use are not accepted), OpenRouter, Claude (Anthropic), Gemini (Google), ChatGPT (OpenAI), DeepSeek, Mistral, Groq, Grok (xAI) and Cerebras.
- Custom providers: any number of services that speak the OpenAI chat completions API, including servers on your own network.
- Each provider has its own address and key. Keys are encrypted with a key kept in Android Keystore.
- Model lists are fetched from each service and can be searched. Models can also be typed by name.
- Test the connection button for every provider.
- Fallback order: when a model is busy, out of quota, rate limited or gone, the next model in your list takes over and the switch is announced. Switching from a free model to a paid one asks first.
- Local servers such as Ollama or LM Studio over plain http, allowed only for private network addresses.
- Web search where the service supports it (Gemini, OpenRouter, Claude), switched per chat.

### Chat

- Replies are rendered from Markdown into native views: real headings, lists, quotes, bold and italic without the marks, code blocks in their own boxes with Copy and Save as a file (with the right file extension), and tables read row by row with column names.
- Replies are never read out on their own. While a reply streams, only a soft sound or vibration plays; when it is finished you hear "Response complete" without any focus change. You move through the reply yourself or press Read last reply.
- One Options button per message. The same actions (copy, share, read aloud, save, regenerate, edit and resend, delete, start a new chat from this message) are also exposed as accessibility actions on every part of the message.
- Read last reply and Stop on the chat screen. Long replies are read in parts within one announcement so they are never cut off.
- Token count for every reply and for the whole chat, with the estimated cost when the service publishes prices; a warning for very large requests.
- Instruction profiles (for example Coding or Short answers) chosen per chat. None exist at first, so no instructions are sent unless you add one.
- Advanced settings: temperature, maximum reply length and thinking level.
- Replies continue in a foreground service when the screen locks; a notification says when they are finished.
- Export or share a whole chat as Markdown or plain text.
- Thinking output from reasoning models is shown in a collapsed section.
- A navigation menu that opens from the left, as in the Claude, Gemini and ChatGPT apps: new chat, accent-insensitive search, chat history with pinned chats first, pin, rename and delete through screen reader actions or a long press, and Settings, Instruction profiles, Back up and restore, Help, About and Privacy at the bottom. While the menu is open the screen behind it is hidden from screen readers; when it closes, focus returns to the menu button. Each chat keeps its own model and its unsent draft.
- Context awareness: a notice appears when a chat nears the model's limit, and a long chat can be summarized into a new one.

### Files

- Text and code files, zip archives (opened on the phone, text files sent one by one; build, dependency and version control folders and binary files are skipped; limits against oversized archives), Word, Excel, PowerPoint and OpenDocument files (text extracted), images and PDF files.
- No fixed size limit: files are added while they fit the selected model; files that do not fit are listed and can be picked and sent in another message.
- A separate image and document model can be chosen for messages with images or PDF files.
- Share target: send text and files to Köprü from any app.

### Voice input

- The message box is a plain multi-line text field that is never rebuilt, disabled or given a different input type while you type or while a reply streams, so the keyboard's voice typing (for example Gboard's microphone) keeps working.
- A Dictate button uses the phone's speech recognition and puts the text into the box without sending it.
- There is no voice conversation mode by design.

### Accessibility

- Every control has a label in the selected language. There are no unlabeled buttons and no custom-drawn controls or web views.
- Every screen announces its title. Long pages (Help, About, Privacy policy) are split into headings, paragraphs and list items instead of one block of text.
- Help is organized in sections that expand and collapse; screen readers hear the expanded or collapsed state.
- Text whose language differs from the phone's language carries a locale span, so text-to-speech engines pick the right voice for Turkish or English. Text in the phone's own language is left unmarked, so the voice is not switched needlessly on every item. Replies are checked for their language the same way.
- Only standard Android accessibility APIs are used, so the app works with TalkBack and other screen readers built on the same framework.
- Speed: storage, encryption, file and Markdown work runs in the background, and lists redraw only the rows that changed.

### Language

- Turkish and English, asked on first launch and changeable in Settings. The change applies immediately to every screen, message, error and help text.
- Per-app language is also supported from Android's own settings on Android 13 and newer.
- No hidden instructions are sent to models. There are no instruction profiles at first.

### Privacy

- No server, no ads, no analytics, no tracking.
- Chats stay on the phone. Requests go directly from the phone to the provider you chose.
- Backup and restore in a single file. With a password, the whole file is encrypted (PBKDF2 and AES-256-GCM, no fixed key in the app) and includes the API keys; without one, no keys are included. Restore can merge or replace.
- Update check against this repository's releases, only when you press the button.

## Building

The project uses Kotlin, AndroidX and classic Android views.

- Android Gradle Plugin 8.7, Gradle 8.9 (wrapper included), Kotlin 1.9
- compileSdk and targetSdk 35, minSdk 26
- Java 17

Build a release APK:

```
./gradlew assembleRelease
```

The GitHub Actions workflow in `.github/workflows/build.yml` builds the APK on every push to `main` and publishes it on the Releases page.

### Signing

Release builds are signed with a fixed key so updates install over older versions. The key is never stored in the repository. The workflow reads it from these repository secrets:

| Secret | Content |
| --- | --- |
| `KOPRU_KEYSTORE_BASE64` | The keystore file, base64 encoded |
| `KOPRU_STORE_PASSWORD` | Keystore password |
| `KOPRU_KEY_ALIAS` | Key alias |
| `KOPRU_KEY_PASSWORD` | Key password |

Without these secrets the build still succeeds, but the APK is signed with a temporary key and its name ends with `-test`.

### Version

The version is set only in `app/build.gradle` (`versionName` and `versionCode`). The app reads it at runtime for Settings and About.

## Project layout

- `App.kt`, `Prefs.kt`: application start and settings
- `Providers.kt`, `Api.kt`, `Crypto.kt`: providers, network calls and key encryption
- `Generator.kt`: sending messages, streaming, fallback and summaries
- `ChatStore.kt`, `Attachments.kt`, `Backup.kt`: chats, files and backups
- `Markdown.kt`: turns replies into separate readable blocks
- `Text.kt`, `Strings.kt`, `Ui.kt`: language marking, strings and accessible view helpers
- Activities: splash, language, chat list, chat, settings, providers, model picker, fallback order, help and text pages
- `assets/`: Help, About and Privacy policy texts in Turkish and English

## License

MIT. See [LICENSE](LICENSE).
