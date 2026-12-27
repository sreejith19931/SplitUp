# Play Console update guide — listing fix (27 Dec 2026)

Everything in `play_store_screenshots/upload_ready/` is ready to upload.
You only need Play Console access; no code or APK change is required.

## What is wrong today (and what replaces it)

| Live today | Problem | Replacement |
|---|---|---|
| Title "SplitUp Finance" | Sets banking expectations; repo title was 32 chars (over Play's 30 limit) | **SplitUp: Split Bills & Budgets** (exactly 30 chars) |
| Settings screenshot with `user@splitup.app`, "Last synced: Nov 17, 2026" | Reads as a test build | `framed_03_settings.png` (Guest profile, no email) |
| Empty dashboard/groups/personal shots (€0.00, "No Groups Found") | Looks unfinished | Populated shots: €284.00 spent, real receipt split |
| Feature graphic with the empty €0.00 dashboard | Same problem | Rebuilt `feature_graphic_1024x500.png` |
| Welcome/sign-in as lead screenshot | Least persuasive first image | Dashboard first |

## Step-by-step in Play Console

1. Open **Play Console → SplitUp Finance (com.finance.splitup) → Store presence → Main store listing**.
2. **App name:** replace with `SplitUp: Split Bills & Budgets` (copy-paste from `store_listing_copy.txt`).
3. **Short description:** replace with the 80-char version in `store_listing_copy.txt`.
4. **Full description:** replace the whole field with the full text in `store_listing_copy.txt` (includes an accurate privacy summary — keep it).
5. **App icon:** leave as is (512×512, already correct). If Play asks, upload `upload_ready/app_icon_512.png`.
6. **Feature graphic:** delete the old one, upload `upload_ready/feature_graphic_1024x500.png` (1024×500).
7. **Phone screenshots:** delete all existing phone screenshots, then upload the framed set **in this order**:
   1. `framed_01_dashboard.png`
   2. `framed_02_receipt_split.png`
   3. `framed_03_settings.png`
   4. `framed_04_dashboard_dark.png`
   
   (Plain unframed versions `01_dashboard.png` … `04_dashboard_dark.png` are there if you prefer no headline band.)
8. **Tablet screenshots:** leave the existing 2560×1600 set untouched unless Play flags them.
9. Click **Save**, then **Submit for review** at the top-right. Listing changes go through review — typically 1–3 days for a title change; your app stays live meanwhile.
10. After approval, check the live listing from an incognito window: title, screenshots, and Install button.

## File cheat-sheet (`play_store_screenshots/upload_ready/`)

| File | Size | Upload as |
|---|---|---|
| `framed_01_dashboard.png` | 1240×2680 | Phone screenshot #1 |
| `framed_02_receipt_split.png` | 1240×2680 | Phone screenshot #2 |
| `framed_03_settings.png` | 1240×2680 | Phone screenshot #3 |
| `framed_04_dashboard_dark.png` | 1240×2680 | Phone screenshot #4 |
| `feature_graphic_1024x500.png` | 1024×500 | Feature graphic |
| `app_icon_512.png` | 512×512 | App icon (unchanged) |

## Do not upload

- `play_store_screenshots/screen1_welcome.png` … `screen5_settings.png` (empty states / `user@splitup.app` / Nov 2026 date)
- `play_store_screenshots/marketing_framed/*` (old headlines, empty dashboard in the device mock)
- The old `feature_graphic_1024x500.png` at the folder root (empty €0.00 mock)

## Optional later (needs your phone connected)

If you want a Groups or Subscriptions shot too: connect the phone, keep demo data in place, and capture Dashboard → Groups → a group detail. The website set has no Groups capture, so I did not fabricate one.
