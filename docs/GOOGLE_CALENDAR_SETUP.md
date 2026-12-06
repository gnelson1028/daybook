# Google Calendar setup

Daybook talks to the Google Calendar API directly from the phone. Google needs to know that
requests come from *your* build of the app, which is why there is a one-time setup in the Google
Cloud console. There is no client secret and nothing goes into the repo.

## 1. Create a project
1. Open <https://console.cloud.google.com/> and sign in with the Google account whose calendar you use.
2. Top bar → project picker → **New project** → name it `Daybook` → **Create**, then select it.

## 2. Enable the Calendar API
**APIs & Services → Library** → search **Google Calendar API** → **Enable**.

## 3. Configure the OAuth consent screen (Google Auth Platform)
1. **APIs & Services → OAuth consent screen** (or **Google Auth Platform → Branding**) → **Get started**.
2. App name `Daybook`, your email as support and developer contact. Audience: **External**.
3. **Data access → Add or remove scopes** → add `https://www.googleapis.com/auth/calendar`.
4. **Audience**:
   - While testing, add your own Gmail address under **Test users**. Note that in *Testing* mode Google
     expires the grant after 7 days, so you will be asked to approve access again each week.
   - For a personal app you can instead press **Publish app** (In production). You'll see a one-time
     "Google hasn't verified this app" screen when connecting; choose *Advanced → Go to Daybook*.
     Verification is not required for an app used by fewer than 100 people.

## 4. Create the Android OAuth client(s)
**APIs & Services → Credentials → Create credentials → OAuth client ID → Android**.

| Field | Value |
|---|---|
| Package name | `app.daybook` (or whatever `applicationId` you set in `app/build.gradle.kts`) |
| SHA-1 certificate fingerprint | see below |

Create **one Android client per signing key** you install from:

- **Play Store installs** — Play Console → your app → **Test and release → Setup → App signing** →
  copy the **App signing key certificate** SHA-1. (Play re-signs your upload, so this is the key that matters.)
- **Debug builds from Android Studio** —
  ```
  keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android
  ```
  and copy the `SHA1:` line.
- **A locally signed release APK** — run the same `keytool -list -v` against your upload keystore.

You do **not** need to download a JSON file or put a client ID in the app: Google Identity Services
matches the package name + SHA-1 automatically.

## 5. Turn it on in Daybook
Settings → **Google** → switch **Google Calendar** on → pick your account → **Allow**.
Daybook creates a calendar named **Tasks**, pushes every task that has a time, and keeps it updated
when you edit, complete (title gets a ✓), mark "won't do" (event removed) or delete a task.
Tick the calendars you want to see under **Show calendars**; their events appear read-only on
Today and Calendar and refresh hourly.

### Troubleshooting
- *"Google access was not granted"* right after choosing an account usually means the package
  name or SHA-1 doesn't match an Android OAuth client in step 4, or you're not a test user (step 3).
- Changes in the Cloud console can take a few minutes to apply.
