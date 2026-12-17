/goal Ship Folio as an independent offline knowledge platform people would choose over Kiwix. Deliver a verified Android release first, bring Windows to the same standard, and keep shared code portable to iOS.

Start with the [roadmap](roadmap.md), [compatibility matrix](compatibility.md), [release checks](android/release.md) and the current Git diff. Pick the highest-impact unresolved user failure or release blocker. Reproduce it, implement a coherent fix, verify the real workflow, record evidence and commit locally. Continue without routine check-ins. Keep updates brief, reuse fixtures, and reclaim only disposable artifacts you created.

Prioritize in this order

1. Protect libraries, reading positions, notes and privacy through interrupted downloads, low storage, crashes, permission loss, upgrades and restores. Keep offline use independent of accounts and network services.
2. Make discovery through reading seamless. Test Explore filters, ranked cross-library title and full-text search, snippets, media, linked articles and resume with distinct real ZIMs, JavaScript archives, PDFs and EPUBs. Inspect rendered screens, transitions, accessibility, large text, keyboard use and empty or failed states on each platform.
3. Make knowledge reusable through collections, highlights, citations, export, archive creation and voluntary local sharing. Keep maps to viewing downloads and optional GPS. Defer optional sync and on-device AI until the core release passes.
4. Maintain an evidence-linked Kiwix feature matrix. Compare equivalent devices, archives, queries and cache states. Report repeatable cold and warm startup, search, first readable content, memory, battery and storage results, including regressions and tail latency. Distinguish synthetic stress from real archive scale.
5. Gate each release on security, licensing, dependency provenance, localization, accessibility, migration, recovery, CI, signing and installable packages. Verify fresh installs and upgrades on physical hardware. Record exact builds, checksums, limitations and rollback steps. Keep publishing and production credentials under explicit owner control.

Finish only when critical blockers are closed, core workflows and distribution artifacts have reproducible evidence, and every remaining gap has an explicit disposition. Label unverified claims and preview builds clearly. When blocked, continue independent work and request only the specific missing access or decision.
