# Changelog

English | [简体中文](CHANGELOG.zh-CN.md)

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow semantic versioning.

## [Unreleased]

## [1.2.1] - 2026-12-15

- Fixed: assistant conversations asked on the web did not show up on the phone (the conversation list was fetched only once per launch).
  It is now fetched again when you switch to the Assistant tab, come back from the background or return from a chat, and you can pull to
  refresh; an open chat also picks up new questions from the web when it comes back to the front.
- Improved: AI answers are displayed like ChatGPT and Claude: your questions in a grey bubble; citations as small numbers with a "Sources"
  list under the answer (subject, sender, time; tap to open the email); code blocks with the language and a copy button; clearer spacing
  for headings, paragraphs and lists; an expandable "Thought for N seconds" row; a pulsing dot while the answer is written; copy, share
  and regenerate under each answer.
- Improved: after you send a question it stays at the top while the answer is generated below it, so the beginning is not pushed off
  the screen; a "Scroll to bottom" button appears when you scroll up.
- Fixed: the model name in the chat header no longer overlaps text scrolling behind it.

## [1.2.0] - 2026-12-15

- New: check for and install app updates inside the app. Builds installed from GitHub check once a day and show a dialog when a new
  version is out; "Update" downloads and verifies it, then hands it to the system installer (the first time, allow "Install unknown apps").
  Settings → About lets you check by hand or turn automatic checks off. Updates come from the self-hosted F-Droid repository, the same APK
  with the same signature as for F-Droid clients and Obtainium, so the channels can be mixed; installs made by an F-Droid client or
  Obtainium do not check automatically by default. See ADR 0027.
- Fixed: the last row of bottom sheets (address card, move to, labels, follow-up time, schedule send, contact actions) sat under the
  gesture bar.
- Improved: recent searches are a row of small chips (tap to search, long-press to remove one), and clearing the history is an icon;
  the search text no longer touches the magnifier, and the AI icon is the same size as the magnifier. The contacts search field got the
  same spacing.

## [1.1.0] - 2026-12-15

- New: real-time push through UnifiedPush, new mail arrives within seconds. **The server needs the Web Push channel**, which is still
  waiting to be merged into DaMail (gopkg-dev/damail#67); on current servers the setting does not appear and notifications are still
  checked every 15 minutes, as before. Once the server supports it, Settings → Notifications shows a "UnifiedPush" row and registers
  automatically when a distributor is installed. On phones with Google services gCompat-UP is recommended (delivered through Play
  services, no persistent notification); ntfy works too but keeps its own connection and a persistent notification. The 15-minute check
  stays as a fallback without duplicate notifications; signing out or turning notifications off deletes the push channel on the server.
  Server events such as verification codes and daily reports are shown as notifications as well. See ADR 0026.

## [1.0.1] - 2026-12-15

- Fixed: in the release build these actions said "server version incompatible" and the request was never sent: mark read/unread, star,
  archive, move to trash, delete, move, mark as junk, re-analyze, cancel follow-up, delete report, stop ignoring a contact, manual sync,
  pending drafts. Code shrinking (R8) had removed the return types of these endpoints; debug builds were not affected. CI and the release
  workflow now check for this.

## [1.0.0] - 2026-12-15

First release.

- Sign in to your own DaMail instance: a step-by-step setup wizard that works behind access gateways such as Cloudflare Access (browser
  sign-in or a service token).
- Mail: unified inbox, Gmail-style sidebar (views, categories, labels, mailboxes and folders), search and AI search, swipe actions,
  batch actions.
- Reading: safe rendering of HTML mail, AI summaries and translation, phishing warnings and confirmation for risky links, attachments,
  follow-up reminders, a floating reply bar.
- Compose: rich text, attachments, scheduled send, undo send, draft sync, approving mail drafted by AI.
- Overview, analytics, daily and weekly reports, subscriptions with one-tap unsubscribe, contacts.
- AI assistant: streaming chat, email citations, readable tables.
- Design: miuix, KernelSU-style colors (optional Monet and accent color), liquid-glass tab bar, blurred gradient top bar, dark mode.
- New-mail notifications (real time in the foreground, periodic checks in the background).
- Crash and diagnostic reports: JVM crashes, native crashes and ANRs are collected on the device and sent only after you agree at the
  next start; Settings → About → Diagnostic reports lets you view, share or report them on GitHub.
