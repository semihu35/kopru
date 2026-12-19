# Changelog

## 1.1

- Each message now has a single Options button. The same actions are also in the screen reader's actions menu on every part of the message: copy, share, read aloud, save, regenerate, edit, delete and start a new chat from that message.
- Long replies are read in parts within one announcement, so they are not cut off. Automatic reading stays on by default and can be turned off.
- The chat list keeps focus steady when a section opens or a reply arrives.
- Bare web addresses in replies become real links.
- Token count for every reply and for the whole chat, with the estimated price when the service publishes prices. A notice appears when a single reply sends a very large amount.
- Before switching from a free model to a paid one, the app asks first. This can be turned off.
- Instruction profiles: save several instructions and choose one for each chat. The instructions box of 1.0 becomes a profile.
- Replies keep coming when the screen locks or another app is opened. A notification tells you when a reply is finished.
- Delete a single message, or start a new chat from any message.
- Advanced settings: temperature, maximum reply length and thinking level.
- With a password, the whole backup is now encrypted, chats included. Restore can merge with or replace the chats on the phone. Backup files carry a format version.
- Check for a new version from Settings, only when you press the button.
- Zip archives: build, dependency and version control folders and binary files are skipped; very large or very crowded archives are stopped safely.
- Custom providers on your home network (for example Ollama or LM Studio) can use plain http. Plain http is refused for addresses on the internet.
- Export a whole chat as a text file or share it.

## 1.0

First release of Köprü.

- Chat with your own API keys: EVREN, OpenRouter, Claude (Anthropic), Gemini (Google), ChatGPT (OpenAI), DeepSeek, Mistral, Groq, Grok (xAI), Cerebras and any OpenAI-compatible service.
- Turkish and English interface; the language is asked on first launch and can be changed in Settings.
- Built for screen readers: every control is labeled, headings and expandable sections are marked, replies are split into readable parts.
- Replies rendered from Markdown: headings, lists, code blocks with copy and save, tables read row by row.
- Quiet sound or vibration while a reply is written; the reply is read once when it is finished.
- Fallback order: another model takes over when one is busy or out of quota, and you are told.
- Attach files, zip archives, images, PDF and office documents.
- Dictate button and full support for the keyboard's voice typing.
- Chat list with search, rename, pin and delete; per-chat model; web search where the provider supports it.
- Summarize a long chat into a new one.
- Backup and restore in one file; API keys only with a password you choose.
- No server, no ads, no analytics. Chats stay on the phone.
