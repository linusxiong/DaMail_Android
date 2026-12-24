# Changelog

English | [简体中文](CHANGELOG.zh-CN.md)

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow semantic versioning.

## [Unreleased]

- Fixed: after coming back to the app, new mail could be missing from the list for several seconds, although its notification had arrived. The list,
  the mailboxes, the overview, the outbox and the open mail now refresh as soon as the app has reconnected, also after the connection was lost.

## [1.3.1] - 2026-12-24

- New: push without another app. On phones with Google Play services DaMail now receives its pushes itself: sign in with notifications on and
  that is all, no distributor to install and nothing to set up on the server. If you used gCompat-UP, DaMail switches over by itself and you can
  uninstall it. ntfy and other UnifiedPush distributors still work; choose one in Settings → Notifications.
  On OnePlus and OPPO phones (ColorOS), allow DaMail to auto-start in the system settings, or pushes stop once you swipe it away.
- Fixed: cookies and the access token were saved in no fixed order, so an older one could stay on the phone: you might have to sign in again
  after a restart, or the token could still be there after signing out.
- Fixed: setting up UnifiedPush could leave the server with a push address that was no longer valid. The first push then failed with
  "The push service returned 410" and the channel was deleted, until the app registered again.
- Fixed: the first new mail after signing in and allowing notifications could arrive without a notification.

## [1.3.0] - 2026-12-22

- New design, modelled on Apple's Mail (ADR 0028). Every screen follows it, in light and dark:
  - **Reading**: the mail takes the full width of the screen, without a card or side margins around it. Previous and next are at the top,
    delete, archive, move and reply in a floating toolbar at the bottom; "Reply" opens a sheet with everything else.
  - **Summary**: plain text under the subject, together with the things to do, instead of a grey card. "Summarize" asks for one when there is
    none; the ⋯ next to it copies, renews or hides it. Codes and tracking numbers are small buttons; tap to copy.
  - **Mailboxes**: the Mail tab starts with a page of inboxes, views and folders instead of the drawer. The app still opens on your inbox;
    going back from it leads here. "Edit" hides the rows you do not need.
  - **Message list**: category tabs (Primary, Transactions, Updates, Promotions, All Mail), an unread filter, search and compose at the
    bottom, round swipe buttons (more, flag, archive) with a full swipe to archive, and "Select" for several mails at once.
  - Search, composer, overview, reports, contacts, subscriptions, outbox, assistant, settings and sign-in share the same bars, lists,
    sheets and dialogs. Settings has its own page for the language.
- New: compose the inbox tabs yourself, in Settings → Inbox categories or from the ⋯ menu of the inbox: add, rename, reorder and delete them,
  pick an icon and a color, and choose which AI categories and labels belong to each. A label wins over the AI category. The choice is kept
  on the phone.
- New: the app asks before it deletes, moves to junk, clears the search history, stops analyzing a sender or approves an agent's draft,
  wherever you do it. It also asks before sending without a subject, or without the attachment the text mentions.
- New: move mails to a folder from the list and the search results too, one or several at once; so far only the reader could.
- Changed: tapping a sender's picture opens the mail; to select, use "Select" or a long press. Unread mails have a blue dot instead of
  bold text. Starred is now called Flagged. After deleting or archiving in the reader the next mail opens.
- Improved: HTML mails show their text about half a second sooner. Opening and closing a mail, stepping to the next one, switching tabs,
  the assistant and the composer run more smoothly.
- Fixed: a recipient typed quickly could be cut off in the composer, and the last words typed right before sending could be missing.
- Fixed: the ignore list of the contacts page could briefly show an old state after a change.
- Fixed: pulling down on a list with a collapsed title refreshed it instead of opening the title.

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
