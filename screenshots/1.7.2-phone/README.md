# SplitUp 1.7.2 on the POCO F7 (2026-12-13)

The app sets `FLAG_SECURE`, so Android blocks screenshots of its own windows.
The `.png` files for the app screens are black for that reason. The matching
`.xml` files are the screen dumps taken at the same moment. They hold the text
that was on the screen, with its position, so the check can be repeated
without trust in a picture.

The PDF is different: it opened in a separate app (Adobe Acrobat), which is
not secure, so `4-pdf-text.png` shows the whole page.

| File | What it shows |
| --- | --- |
| `1-dashboard.png/.xml` | The dashboard after launch: `Total Spent`, `€277,07`. |
| `2-group-open.png/.xml` | Group "Test" open: total `€1,50`, member balance `€0,00`. |
| `3-expense-saved.png/.xml` | "Phone check 2" saved: `€2,25`, group total `€3,75`. |
| `4-pdf-share.png/.xml` | The share sheet after "Generate & Share PDF". |
| `4-pdf-text.png` | The PDF page in Acrobat: headings and both rows readable. |

The phone is set to `en-DE` (English language, Germany region). That is why the
PDF shows `Dec 13, 2026` with `€1,50`: English words, German decimal comma.
A German phone (`de-DE`) shows `13.12.2026` and `1.234,56`; the unit tests
cover that form.
