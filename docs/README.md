# Documentation

English | [简体中文](README.zh-CN.md)

DaMail Android is the native Android client for [DaMail](https://github.com/gopkg-dev/damail) and connects to any self-hosted instance.
Every specification and decision is recorded here; when the code and the docs disagree, the docs are corrected first and the code follows.

The specifications, decision records and notes below are written in Chinese.

| Folder | Contents |
|---|---|
| [mistakes.md](mistakes.md) | Mistakes notebook. **Read the entries related to your task before starting**; add to it after a mistake (no duplicates) |
| [adr/](adr/README.md) | Architecture decision records: what was chosen, why, and what was rejected |
| [spec/](spec/) | Specifications: architecture, features, API contract, UI, performance, security, testing, releases |
| [dev/](dev/setup.md) | Local development environment: SDK, emulator, test instance |

## Specifications

- [architecture.md](spec/architecture.md) — modules, data flow, dependency injection, navigation, adding a screen
- [features.md](spec/features.md) — web features → app screens, and progress
- [api.md](spec/api.md) — DaMail endpoints the app uses, authentication, errors, SSE
- [ui.md](spec/ui.md) — UI rules (miuix, wording, icons, state screens)
- [performance.md](spec/performance.md) — performance rules
- [security.md](spec/security.md) — mail rendering, links, storage security
- [testing.md](spec/testing.md) — test strategy and test environment
- [release.md](spec/release.md) — versioning, signing, CI/CD, F-Droid

## Documentation rules

1. **No personal information**: no real instance addresses, user names, email addresses, API keys or local paths. Examples use
   `mail.example.com` and `alice@example.com`. Test data is always synthetic.
2. New decisions get an ADR (numbered in order, template in [adr/README.md](adr/README.md)); an overturned decision gets a new ADR and
   the old one is marked Superseded.
3. Specification changes go in the same commit as the code change.
4. User-facing documents (the root `README.md`, `CHANGELOG.md` and this index) are in English by default, with the Chinese version in the
   matching `.zh-CN.md` file; both link to each other at the top, and changing one means changing the other. All other documents
   (specifications, ADRs, the mistakes notebook, the development setup) are written in Chinese. Code identifiers and API paths stay as they are.
