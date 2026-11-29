# Fanaaru Tailors — shop portal and BML alerts app

Two parts that share one Firebase database:

- **`docs/`** — the shop portal (jobs, measurements, customers, dues, sales, expenses, stock, reports, BML match). Served free by GitHub Pages.
- **`android/`** — *Fanaaru BML Alerts*, an Android app for the phone that gets BML notifications. When money comes in it records the payment on the right job by itself, or flags it in the portal's **BML match** page if it can't be sure.

## How a transfer is matched

1. The job number in the transfer remarks (for example `J-0004`), which slips ask customers to write.
2. Otherwise, the only open job whose balance equals the amount.
3. Otherwise, a job with that balance whose customer name matches the sender.

Anything else is saved as *needs matching* and shown in the portal. A reference already recorded is never counted twice.

## One-time setup

### 1. Firebase (free plan)
1. Go to console.firebase.google.com → **Add project** → name it `fanaaru-shop` (Analytics can be off).
2. **Build → Authentication → Get started → Email/Password → Enable.** Then **Users → Add user** with the shop email and a new password.
3. **Build → Firestore Database → Create database** → location `asia-south1` → production mode.
4. In Firestore **Rules**, paste the contents of `firestore.rules` and **Publish**.
5. **Project settings → Your apps → Web (</>)** → register `portal` → copy the `firebaseConfig` values into `docs/firebase-config.js`.
6. **Project settings → Your apps → Android** → package name `mv.fanaaru.bmlalerts` → download `google-services.json`. Its whole text goes in the GitHub secret `GOOGLE_SERVICES_JSON`.
7. **Authentication → Settings → Authorized domains → Add** `ibrahimmohamed-hub.github.io`.

### 2. GitHub
- Secrets (Settings → Secrets and variables → Actions): `GOOGLE_SERVICES_JSON`, `KEYSTORE_B64`, `KEYSTORE_PASSWORD`.
- Pages (Settings → Pages): branch `main`, folder `/docs`.
- Every change under `android/` builds a new APK under **Releases**.

### 3. The shop phone
1. Download `fanaaru-bml-alerts.apk` from **Releases** and open it (allow *Install unknown apps* for the browser).
2. Open the app → sign in with the shop email → **Allow notification access** → **Allow this app's alerts** → **Keep running in the background**.
3. Make sure BML Mobile Banking notifications are switched on.
4. Paste a real BML alert into **Test the reader** to check the amount, sender and reference are read correctly.

Keep the phone on and online. If it is offline, alerts wait on the phone and are sent when it reconnects.
