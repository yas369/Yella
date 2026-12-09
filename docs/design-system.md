# SMS Ledger: Design System

**The design system now lives in [`design.md`](../design.md) (v3.2, 2026-12-09).** This file used to describe a Material 3 Expressive design with dynamic colour. That direction was replaced by the iPhone-style design on 2026-12-06, so the old text was removed to stop two rulebooks contradicting each other. It is still in git history if you need it.

## Where each part lives

| Topic | Rulebook | Code |
|---|---|---|
| Direction and principles | `design.md` section 1 | n/a |
| Type (Inter, IBM Plex Mono for SMS) | `design.md` section 3 | `ui/theme/Type.kt` |
| Colour, state colours, tiles | `design.md` section 4 | `ui/theme/Color.kt` |
| Spacing, radius, elevation | `design.md` section 5 | `ui/theme/Theme.kt` (`Space`, `Radius`, `Size`) |
| Glass (fake glass everywhere, real blur on Android 12+, readability rules) | `design.md` section 6, Glass | `ui/components/Glass.kt` |
| Components (sections, rows, chips, buttons, decision cards, dock) | `design.md` section 6 | `ui/components/` |
| Motion and transitions | `design.md` section 6, Motion | `ui/theme/Theme.kt` (`LedgerMotion`), `ui/components/Motion.kt` |
| Screens | `design.md` section 7 | `ui/*` |
| Accessibility | `design.md` section 10 | n/a |
| What never to do | `design.md` section 11 | n/a |

## Decisions that survived from the old design

- Status colours are fixed, never themed, and always come with words ("81%", "over limit").
- One big number per screen.
- Tap targets are at least 48dp.
- The home-screen widget and launcher shortcut stay.
