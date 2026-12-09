# Design review: the To review screen (9 Dec 2026)

Reviewed from the code (`ui/needs/NeedsYouScreen.kt`, `NeedsCards.kt`, `LedgerStore.kt`) and `design.md`. Not run on a device. The screenshots in `docs/preview/` are from 12 Nov and show the old version, so they were not used for this review.

## What is already right
- One decision card at a time, newest first, with "N left". The old long scroll of 24 cards is gone.
- "Lent" is separated from the spending categories, as `design.md` asks.
- The SMS excerpt is on every card. The whole queue has swipe-to-skip with a TalkBack action.
- Old items (over 60 days) wait in an Older card instead of blocking the queue.

## What to change, most useful first

| # | Finding | Evidence | Suggested change |
|---|---|---|---|
| 1 | **Three ways to skip the same card.** | New payee and Bulk cards have an in-card "Skip" button, every card has "Skip for now" under it, and swiping skips too. | Keep swipe and "Skip for now". Remove the in-card Skip. One fewer button to misread, and the card's single filled action stays obvious. |
| 2 | **Where does a skipped item go?** | `LedgerStore.skip` only removes the item from the `needs` list. The all-done text says skipped items "stay available from Home". | Check that is true for every card type. For "Couldn't read" especially: the product rule is that nothing from a confirmed sender is silently dropped (`productcontext.md`). If skip loses it, say so on the card or keep it in a Skipped list. |
| 3 | **The question is the smallest text on the card.** | `Kind("Which category?")` is `bodySmall` in secondary grey, and the payee and amount are larger. The question is the one thing the user must answer. | Make the question the card's heading and demote the kind to a label if it is needed at all. This changes `design.md` section 6, Decision cards, which currently asks for a Footnote. |
| 4 | **Category chips are in a fixed order.** | `CategoryChips` renders `categories` as given, wrapping onto about four rows. | Put the most-used categories first, and the one used last time for this payee first of all. Most answers then sit in the first row, which matters more than anything else on a 24-item queue. |
| 5 | **The count appears twice.** | The title shows "To review (24)" and the line below says "24 left · newest first". | Keep the line under the title, drop the number from the title. |
| 6 | **"Skip all older" is the filled button.** | On the Older card it is `Emphasis.Primary`, and one tap clears every item older than 60 days. | Make "Review them one by one" the primary and "Skip all older" a plain button, or confirm with the count. Check the snackbar Undo restores all of them. |
| 7 | **Doc and code disagree on the empty state.** | `design.md` says "Nothing to review." and nothing else. The code adds a sentence and a "Back to Home" button. | Keep the code (the button is useful) and update `design.md` section 9. |
| 8 | **Glass.** | The card is `Surface(color = c.surface)`. | Under `design.md` v3.2 it becomes a glass card (85% / 80% `surface`, hairline). The SMS excerpt keeps its solid `bg` block. Nothing else about the screen changes. |

## Not changed in this pass
No Kotlin was changed. The Android SDK is not available where this was written, so nothing could be built or run. The changes above are task T30 in `tasks/todo.md`; the glass work is T29.
