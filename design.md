# SMS Ledger — Design brief

This file is the visual and UX rulebook for the app. Every UI change must follow it. When a screen doesn't match this brief, the screen is wrong, not the brief.

Companion to `logic.md` (what the app does). This file covers how it looks and feels.

**Revised 2026-12-09 (v3.2):** glass decision made. Fake glass everywhere on all Android versions, real backdrop blur as a bonus on Android 12+, and readability rules that win over looks (see Glass in section 6). The page now has a soft neutral wash so the glass has something to show. Rules marked **v3.2** are what changed.

**Revised 2026-12-06 (v3.1):** the flat iOS "inset grouped" look gained depth, a hero, tiles, frosted glass, quick actions and iOS-style screen transitions. Behaviour, wording and money formatting did not change. Rules marked **new** are what changed from v2.

---

## 1. Design direction

**One question, answered at a glance: "How much can I spend today?"**

The app has one job, and the first screen answers it before the person has finished looking. Everything else is there to support that number or to stay out of its way.

Four principles to judge every screen by:
1. **One hero per screen.** One thing is large, and everything else is smaller. If two things compete, one of them is wrong.
2. **Quiet until it matters.** The page is calm and neutral. Colour appears only when the money is near or over the limit, or when it tells you what a row is.
3. **Precise.** Numbers line up, amounts are exact, spacing is on the scale. Nothing is "about" right.
4. **Honest.** Show the evidence (the real SMS) and never hide uncertainty.

The feel: a well-made iPhone system app. A light grey page, white rounded cards, large bold titles, one blue accent. It should look expensive because it is restrained, not because it is decorated.

---

## 2. Data rules (non-negotiable)

- **No sample, seed, demo or placeholder data anywhere in the shipped app.** No fake names, merchants, accounts or amounts in any build variant shown to users.
- Every number and name on screen comes from the user's own SMS or the user's own manual entries.
- A fresh install with no data shows **empty states** (section 9), not fake content.
- Reading and sorting messages runs off the main thread. The UI only displays results and asks for decisions.
- Previews and screenshots for development use clearly synthetic data that lives **only** in preview/test code, never in the app's runtime data.

---

## 3. Typography

**Font family: Inter** for all UI text, bundled as one variable font (`res/font/inter.ttf`, SIL Open Font License, see `docs/licenses/Inter-OFL.txt`). **IBM Plex Mono** only for raw SMS excerpts.
- Bundled, never downloaded at runtime, so it renders identically offline.
- Apple's own typeface (SF Pro) is licensed for Apple devices only and must **not** be shipped.

**Weights:** Regular (400), Medium (500), SemiBold (600), Bold (700).

**Type scale (sp):**

| Role | Size | Weight | Use |
|---|---|---|---|
| Display number (**new**) | 64 | Bold | The Today hero amount only. One per app. |
| Hero number | 48 | Bold | Number pad and edit-sheet amounts |
| Large title | 34 | Bold | The title at the top of a tab: Today, Insights, History, Settings |
| Title | 22 | Bold | Sub-screen titles, sheet and onboarding titles, card amounts |
| Headline | 17 | SemiBold | Row titles that need weight, filled-button labels |
| Body | 17 | Regular | Row primary text, amounts in rows |
| Subhead | 15 | Regular | Secondary lines, chips, segmented controls |
| Footnote | 13 | Regular | Row captions, section headers (in capitals) |
| Caption | 12 | Regular | SMS excerpts |
| Tab label | 11 | Medium | Bottom bar labels |

Large sizes are set slightly tight (negative tracking) so big numbers feel solid.

**Money formatting**
- Always **tabular (fixed-width) numerals** for any amount, so columns align.
- Indian grouping: ₹1,00,000, not ₹100,000.
- Always the ₹ symbol, no space: ₹1,299. Never "Rs", "INR" or "1299.0".
- Paise only when non-zero: ₹1,299 and ₹1,299.50, never ₹1,299.00.
- Amounts right-aligned in lists.
- Debits shown plain; credits prefixed with "+" in the credit colour. Never use a minus sign for debits.

---

## 4. Colour

**Material You dynamic colour is OFF.** The app uses its own fixed palette. Both light and dark themes are supported; follow the system setting unless the user picks one in Settings.

### Tokens

| Token | Light | Dark | Use |
|---|---|---|---|
| `bg` | #F2F2F7 | #000000 | Page background behind sections |
| `surface` | #FFFFFF | #1C1C1E | Grouped sections, cards, sheets |
| `text` | #000000 | #FFFFFF | Primary text |
| `text-secondary` | #6C6C70 | #98989F | Captions, section headers |
| `divider` | #C6C6C8 | #38383A | Hairline separators between rows |
| `fill` | #E5E5EA | #2C2C2E | Secondary buttons, chips, text fields, segmented track, bar track |
| `raised` | #FFFFFF | #636366 | The selected segment of a segmented control |
| `accent` | #007AFF | #0A84FF | Primary action, links, selected tab |
| `on-accent` | #FFFFFF | #FFFFFF | Text on accent fills |
| `over` | #D70015 | #FF453A | Over limit, destructive rows |
| `near` | #B25000 | #FF9F0A | Near limit (80%+), review badge |
| `credit` | #248A3D | #30D158 | Credit amounts |
| `lent` | #8E8E93 | #8E8E93 | Lent rows, chevrons |
| `on` | #34C759 | #30D158 | Switches that are on |

Light-theme text colours are the darker "accessible" variants so they stay above 4.5:1.

### Category and settings tiles (**new**)
Tiles use the iOS system hues. They tell you what a row is, never how you should feel about it.

| Hue | Hex | Used for |
|---|---|---|
| Orange | #FF9500 | Food, daily limit, budget |
| Green | #34C759 | Groceries, owed, exports |
| Blue | #007AFF | Travel, accounts, transfers |
| Pink | #FF2D55 | Shopping |
| Red | #FF3B30 | Health, notifications, delete |
| Purple | #AF52DE | Fun, widget |
| Teal | #30B0C7 | Bills, balances |
| Indigo | #5856D6 | Rent, EMI, categories |
| Grey | #8E8E93 | Anything uncategorised, lent, not counted |

### Colour rules
- **Colour means state or kind, never decoration.** If something is coloured, the user should be able to say why.
- **Accent** is used for the primary action on a screen, tappable text, and the selected tab.
- The **hero number** is `text` normally, `near` at 80%+, `over` past the limit.
- **The hero card wash (new):** the top of the hero card carries a soft wash of the state colour (accent when fine, `near` near the limit, `over` past it) at 16% fading to `surface`. This is the only gradient in the app.
- **Lent** rows: text and amount in `lent` grey, plus a small "Lent" label. Never rely on colour alone.
- No glows or coloured shadows. The **page wash (v3.2)** is the one tinted background: neutral and low-chroma, never a state colour (section 6, Glass).

---

## 5. Spacing, shape, elevation

- **Spacing scale (dp):** 4, 8, 12, 16, 24, 32. No other values.
- **Screen side margin:** 16dp. Content inside a section is inset a further 16dp.
- **List row height:** 56dp minimum (single line + caption).
- **Corner radius (changed):** sections and cards **16dp** (was 12); the hero card **24dp**; buttons and text fields 12dp; sheets and dialogs 20dp; segmented control 12dp with an 8dp selected segment; chips, badges and the add button fully rounded.
- **Separators:** 0.5dp hairline in `divider`, inset 16dp on the leading side, never under the last row of a section.
- **Elevation (v3.2):** cards are glass surfaces that separate from the page by their translucent `surface`, a hairline edge and, in light mode only, one soft shadow (section 6, Glass). No other shadows, no stacked elevation levels.
- **Touch targets:** 48dp minimum.

---

## 6. Components

### Grouped sections (the default container)
- Every list (home recent, history days, owed to you, settings, accounts) is an **inset grouped section**: a `surface` block inset 16dp from the screen edges with 16dp outer corners, rows separated by hairlines.
- A section may have a **header**: Footnote, capitals, `text-secondary`, aligned with the section's content.
- Row layout: tile (left) · title (Body) with caption below (Footnote) · amount (Body, tabular, right-aligned), a switch, or a chevron (right).
- Rows that open another screen end in a small grey **chevron**. Rows that toggle something end in a **switch**; the whole row toggles.
- Tap a transaction row to open edit. No chevron on transaction rows.

### Hero card (**new**)
The Today screen's answer. A 24dp card with the state wash (section 4):
1. The amount in **Display** size, `text` / `near` / `over` by state, with the phrase "left today" or "over limit" beside it. On first open the number **counts up** from zero (600ms) so the answer arrives rather than appears. It never animates again for the same value.
2. "₹Y of ₹Z spent" in Subhead, `text-secondary`.
3. The limit bar.
4. When over, one line naming the biggest payment.

### Glass (**v3.2, decided 2026-12-09**)
**Decision:** glass is the app's surface language on every Android version (minSdk 26). It comes in two tiers. Real blur is a bonus on Android 12+, never a requirement for the look. Readability wins over looks every time the two disagree.

**Tier 1: fake glass (all versions).** No blur. The look comes from a translucent surface over a soft page wash.
- **Page wash:** a vertical gradient from `bg` to `bg` mixed with 6% `accent` (light) or 10% `accent` (dark). Neutral and low-chroma. It never uses `near`, `over` or any other state colour, so colour still only means state or kind.
- **Glass card** (sections, decision cards, hero card, sheets, dialogs): `surface` at 85% (light) / 80% (dark), a 0.5dp hairline edge (8% `text` in light, 14% in dark), and in light mode one soft shadow (blur 8dp, offset 2dp, 6% black). In dark mode the edge does the work and there is no shadow.

**Tier 2: real blur (Android 12+ only).** Backdrop blur 24dp under a 60% tint of `surface`, the same hairline edge and 3% noise. Allowed only on surfaces that float over scrolling content: the **bottom bar**, the **quick-action dock**, and a top bar once content scrolls under it. On Android 8 to 11, and when the device reports low RAM, these surfaces drop the blur and use 92% `surface` instead.

**Readability rules (hard):**
1. All text is at least 4.5:1 (3:1 for large text such as the hero) measured against the worst point of the page wash under it, in light and dark.
2. Amounts, payees and SMS excerpts never sit directly on the page wash, and never on a surface below 80% effective opacity.
3. State colours (`near`, `over`, credit green) appear on text, the limit bar and the hero card wash only. Never on the page wash.
4. On Android 14+, when the system Contrast setting is above Standard (`UiModeManager.getContrast()`), every glass surface becomes opaque `surface`, with no shadow and no page wash.
5. At most two blurred surfaces on screen at once, and none inside a list row.
6. SMS excerpts keep their solid `bg` block inside the card. They are the evidence and must always be legible.

**Where it is checked:** a screen is not done until its light and dark previews show the lowest-contrast text still passing rule 1, and a screenshot on an Android 10 emulator looks right without blur.

### Quick-action dock (**new**)
- A glass capsule (Tier 2) floating 12dp above the bottom bar on Today, with three one-tap actions: **Add** (filled `accent`), **Review** (with the number waiting), **Insights**.
- It replaces the need to hunt through tabs or menus for the three most common jobs. Each button shows its words, not only an icon, and is 44dp tall.
- The list on Today keeps 72dp clear underneath so the last row is never hidden.
- Only on Today. Other screens do not get a dock.

### Tiles (**new**)
- **Round tile (ledger rows):** 40dp circle, the row's hue at 14% opacity, the glyph in the full hue. Shows the category: Food, Groceries, Travel, Shopping, Health, Fun, Bills, Rent, EMI. Income = green down arrow, transfer = blue swap, lent / not counted = grey receipt, uncategorised = grey payment glyph. A category the user made themselves gets the neutral category glyph.
- **Square tile (Settings rows):** 30dp rounded square, solid hue, white glyph, as in iOS Settings.
- Tiles are decorative: no content description, the row text says everything.
- Glyphs are Material Symbols Outlined. Apple's SF Symbols are not shipped.

### Decision cards
- Items that need a user decision (To review) are separate `surface` cards, 16dp radius, no border. One card at a time, newest first.
- Every decision card shows:
  1. What kind of decision (Footnote, `text-secondary`), e.g. "Which account?"
  2. The transaction: amount + payee + time
  3. **The SMS excerpt** that triggered it, in Plex Mono Caption, one or two lines, with the key part visible
  4. The actions

### Buttons
- **Primary:** filled `accent`, 12dp radius, 48dp tall, Headline label. **At most one per card or screen.**
- **Secondary:** filled `fill` with `accent` label, same shape.
- **Text button:** plain `accent` label.
- **Dismissive** ("Neither is mine", "Not a transaction", "Skip"): plain label in `text-secondary`.
- Stacked full-width buttons are only used when the options are equal choices (e.g. picking between two accounts); otherwise side by side.
- The round `accent` "+" in the Today header and the dock's Add button do the same job; both stay, because one is for the top of the screen and one for the thumb.

### Segmented control
- For one-of-a-few choices (Spent | Received, Mine | Not mine, System | Light | Dark): a `fill` track with the selected segment in `raised` and SemiBold text. 48dp tall overall.

### Switches
- On = `on` green track with a white thumb; off = `fill` track with a white thumb, no border.

### Chips
- Capsule shape, `fill` background, no border, Subhead text. Selected = filled `accent`.
- Chips **wrap onto multiple lines**. Never a horizontally scrolling row that hides options off-screen.
- "Lent" and "Self-transfer" chips are visually separated from spending categories (after a small gap), because they change how money is counted.

### Text fields
- A `fill` block with 12dp radius and no border; the cursor is `accent`.

### Progress (limit)
- **10dp** bar (was 8) with fully rounded ends, full width, `fill` track, fill in `text` / `near` / `over` by state. On the hero card the fill is `accent` while the state is fine.
- No circular rings or gauges.

### Bottom bar
- Four tabs, in the order of the `Tab` enum in code: Home, Activity, Insights, Settings. Tier 2 glass (above) with a hairline on top. Selected = filled glyph in `accent`; no pill indicator.
- Switching tabs gives a light haptic tick (**new**). Haptics are used only for tab changes and confirming a decision, never on every tap.

### Icons
- Material Symbols Outlined, 20dp in rows, 24dp in the bottom bar. The back button is a thin left chevron in `accent`.

### Motion
- 150–220ms, standard easing for everything small. No bounce, spring or playful animations.
- **Screen push (new):** a full screen (To review, Owed, Accounts and the other sub-screens) slides in from the right over the old one in 320ms; the old screen drifts left by a third of the width. Back reverses it.
- **Tab switch (new):** the new tab fades in over 220ms with a small upward slide while the old one fades out in 110ms.
- The hero count-up (600ms, standard easing) is the one long animation, once per launch.
- Resolved To-review cards slide out; the count updates.
- Undo is offered via a snackbar for 5 seconds after any decision or edit.
- Respect the system "remove animations" setting: no count-up, no slides.

---

## 7. Screens

### Today
Order, top to bottom:
1. **Date and title:** the date in small capitals, then the large title "Today", with the round add button on the right.
2. **Hero card:** section 6.
3. **Last 7 days:** a strip of seven bars, tappable, opens Insights.
4. **Summary section:** "₹N spent in [month]" (opens History), then "To review" with a count badge when N > 0, then "Finish setting up" when it applies.
5. **Recent:** a section of the last ~10 rows, ending in a "See all" row in `accent`.

No other widgets on Today.

### Insights
- Large title, a month switcher, a 7-day chart with amounts, spend by category, spend by account. Tapping a bar opens History for that day.
- Category and account rows carry the same tiles as the ledger.

### To review
- Title: "To review", with "N left · newest first".
- One decision card at a time (section 6). Messages older than 60 days sit in an "Older" card with "Skip all older".
- Similar items are grouped with a bulk action, e.g. "6 payments to SWIGGY · Tag all as Food". Messages with no readable payee are never grouped.
- Empty: "Nothing to review." and nothing else.

### History
- Large title, then a search field (payee or amount).
- Filter chips below: date range, account, category, type. Filters wrap; active filters are filled `accent` with an ×.
- One section per day, with a header: the day in capitals on the left, the day's total spent on the right.

### Owed to you
- Header line: "₹X owed by N people" (Body).
- One section of people: name, "since [date]" caption, amount right.
- Tap a row to see that person's lent entries and repayments, with two actions: **Mark repaid** and **Write off**.

### Couldn't read
- Shown as cards in To review: sender, time, SMS excerpt (Plex Mono).
- Tap: a sheet where the user taps the amount in the message, then picks debit / credit / not a transaction, then "Just this one" or "All like this".
- Learned templates are viewable and undoable in Settings.

### First run
1. **Permission explanation screen** before the system SMS prompt: plain explanation of what's read, that nothing leaves the phone, and that manual mode works without it. (Also required by Play Store prominent-disclosure rules.)
2. **Reading:** a progress bar while messages are read and, after confirmation, while past transactions are added.
3. **Account confirmation:** the accounts and wallets that appear in 10 or more messages, each with how often it was seen and a "Mine | Not mine" segmented control. One "Done" primary button.
4. **Set daily limit:** one numeric field, one button.

### Manual entry
- A sheet with Spent | Received, the amount, an optional "Where?" field, category chips and a number pad.
- Defaults: today's date, spent. Save is one primary button.

### Settings
- Large title, then sections, each row with a square tile: Spending (daily limit, categories, owed to you), SMS capture (read bank SMS, accounts, learned messages), Reports and budget, Backup and security, Notifications, Appearance (theme, widget), Your data (storage note, privacy policy, last crash report when there is one, delete all data).

### Widget
- `surface` background with 24dp corners, the amount in Bold, a 10dp bar, and a round `accent` "+" button in the taller size. Fixed palette, never the wallpaper's.

---

## 8. Copy

- **Plain and short.** "5 to review", not "5 to go · one tap each".
- **Say what happened, with numbers.** "₹1,000 out of CUB ••1234 and ₹995 into Amazon Pay, 2 min apart."
- No exclamation marks, emoji, jokes or cheerleading ("Great job!", "You're on fire").
- No financial advice or judgement ("You're spending too much on food").
- Account masks always written as "••1234".
- Dates: "Today", "Yesterday", then "12 Sep". Year only when not the current year.
- Section headers are written in sentence case in code and shown in capitals.

---

## 9. Empty and error states

Every list has an empty state: one line of `text-secondary`, no illustration.

| Screen | Empty text |
|---|---|
| Today recent | "No transactions yet. They'll appear here as bank SMS arrive." |
| Today (manual mode) | "No transactions yet. Tap + to add one." |
| To review | "Nothing to review." |
| History search | "No transactions match." |
| Owed to you | "Nobody owes you anything." |

- SMS permission denied: a single row on Today, "Automatic capture is off · Turn on", tapping to the permission explanation screen.
- Notifications denied: a caption on the switch rows in Settings only; never nag on Today.

---

## 10. Accessibility

- Text contrast at least 4.5:1 against its background in both themes. Tile glyphs are decorative and exempt, because the row text carries the meaning.
- The UI must work at 200% system font size without clipping amounts (amounts wrap below the payee if needed; the hero phrase wraps below the number).
- Never use colour as the only signal (lent has a label, over-limit has the word "over", tiles are never the only sign of a category because the caption says it).
- Every icon-only button has a content description. Switch rows and segmented controls announce their state. The hero card is read as one sentence: "₹160 left today. ₹340 of ₹500 spent."

---

## 11. Never do

- Sample, seed or demo data in the shipped app
- Material You dynamic colour
- Shipping Apple's SF fonts, SF Symbols or other Apple assets
- Glows, coloured shadows, or shadows on anything except light-mode glass cards
- Real blur on more than two surfaces at once, or inside a list row
- Gradients anywhere except the page wash and the hero card wash
- Body text, amounts or payees directly on the page wash, or on a surface below 80% opacity
- Glass that only passes the readability rules in light mode
- Full-width rows on the bare page background (rows always sit in a section)
- Horizontally scrolling chip rows that hide options
- More than one primary (filled accent) button per card or screen
- Circular progress rings for the limit
- Two heroes on one screen
- A dock on any screen except Today
- Decorative illustrations, emoji, celebratory animations
- Haptics on every tap (tab changes and dock buttons only)
- Amounts without tabular numerals, or formatted as "Rs" / "1299.0"
- A decision card without the SMS excerpt that triggered it
