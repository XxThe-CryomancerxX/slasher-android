# Run the Slasher account service on PythonAnywhere

The public Slasher 4.0 APK connects to `https://thecryomancer.pythonanywhere.com` automatically and uses the same account API as the 4.0.2 preview. The steps below document the initial server upgrade from API 2 to API 3. A server already reporting `accountApi: 3` can serve the public app.

## Enable the Slasher 4.1 profile and friends

1. Use the backup commands below to preserve the current account database, signing key, and configuration.
2. In Bash, fetch the 4.1 branch. The commands work with the original single-branch clone.

   ```bash
   git -C ~/slasher-android remote set-branches --add origin slasher-4.1
   git -C ~/slasher-android fetch --depth 1 origin
   git -C ~/slasher-android switch --track origin/slasher-4.1
   ```

3. Make sure your web app's Python environment provides Pillow with JPEG support. Run the following using the same Python version and virtual environment shown on the **Web** tab. On the standard Python 3.13 setup, run `pip3.13 install --user Pillow` if the check fails. If the site uses a virtual environment, activate it and run `python -m pip install Pillow` instead. [Installing modules on PythonAnywhere](https://help.pythonanywhere.com/pages/InstallingNewModules/)

   ```bash
   python3.13 -c 'from PIL import features; assert features.check("jpg")'
   ```

4. Press **Web → Reload** and check that HTTPS `/healthz` reports `accountApi: 4`. The existing WSGI configuration and database path carry forward. Check sign-in and library sync with a test account, then use two test accounts for an end-to-end invitation, acceptance, avatar upload, opt-in listening, and a shared mix. Each account starts with both social privacy switches off.

## Upgrade an existing 4.0.1 test server

1. In **Consoles → Bash**, back up the existing database and its signing key in a private directory.

   ```bash
   backup=$(mktemp -d ~/.slasher-backup.XXXXXX)
   python3 - "$backup" <<'PY'
   from pathlib import Path
   import shutil
   import sqlite3
   import sys
   from contextlib import closing
   data = Path.home() / ".slasher-beta"
   destination = Path(sys.argv[1])
   with closing(sqlite3.connect(f"{data.as_uri()}/accounts.sqlite3?mode=ro", uri=True)) as source:
       with closing(sqlite3.connect(destination / "accounts.sqlite3")) as copy:
           source.backup(copy)
   shutil.copy2(data / "auth.key", destination / "auth.key")
   shutil.copy2(data / "config.json", destination / "config.json")
   PY
   ```

2. Add the new preview branch to the checkout and switch to it. The original setup subscribed to a single branch.

   ```bash
   git -C ~/slasher-android remote set-branches --add origin slasher-4.0.2-preview
   git -C ~/slasher-android fetch --depth 1 origin
   git -C ~/slasher-android switch --track origin/slasher-4.0.2-preview
   ```

3. In **Web**, select the web app and press **Reload**. Open its HTTPS address followed by `/healthz` and check for `{"status":"ok","mode":"slasher","accountApi":3}`. The existing WSGI file, server address and database directory carry forward.
4. Install **Slasher-4.0.2-servidor.apk** over the previous private server app. To keep an existing account, open **Conta Slasher** if already signed in or choose **Migrar conta cadastrada por e-mail** on the login screen. Sign in as before. If the account uses email verification for sign-in, enter its code. Choose a username, confirm the existing password and save the new recovery code. Account IDs and their per-profile libraries stay linked.
5. When the old accounts you intend to keep have migrated, set the PythonAnywhere config to `{"email_enabled": false}` and reload. Email-based account flows then stop. New username accounts work with either setting.

## Set up a new username-only server

1. In **Consoles → Bash**, set up the checkout and private configuration.

   ```bash
   git clone --depth 1 --branch slasher-4.0.2-preview --single-branch https://github.com/XxThe-CryomancerxX/slasher-android.git ~/slasher-android
   mkdir -p -m 700 ~/.slasher-beta
   chmod 700 ~/.slasher-beta
   umask 077
   printf '%s\n' '{"email_enabled": false}' > ~/.slasher-beta/config.json
   ```

2. In **Web → Add a new web app**, keep your PythonAnywhere address, choose **Manual configuration** and select **Python 3.13**. Open the **WSGI configuration file** from that tab and set the following.

   ```python
   from pathlib import Path
   import sys

   home = Path.home()
   sys.path.insert(0, str(home / "slasher-android" / "scripts" / "auth-dev"))
   from slasher_hosted import make_application

   application = make_application(home / ".slasher-beta" / "config.json")
   ```

3. Enable **Force HTTPS**, press **Reload**, and check the HTTPS `/healthz` endpoint for `accountApi: 3`. Keep the web app renewed through the Web tab. [PythonAnywhere web app setup](https://help.pythonanywhere.com/pages/WebAppBasics/)

## Test restoration on Android

1. Create a disposable username in the preview and save the recovery code. Play a track, add a favorite and a playlist, and save a video reference by completing a download.
2. Open **Conta Slasher → Sincronizar biblioteca** and wait for **Biblioteca sincronizada**. On a second device or a clean test install, connect to the same HTTPS address and sign in with that username. Verify the playlist, favorite, listening summary, and video reference. When the corresponding file exists and Android allows access, Slasher can relink it. If the file is missing and its saved link is usable, download it again.
3. Sign in with another username and check that the first account's saved library is absent. Verify password recovery using the disposable account and save the replacement code.

Keep private backups of `accounts.sqlite3` and `auth.key`. The preview stores up to 6 MiB of library metadata per profile and 100 MiB across profiles. Full audio, video, and custom cover images stay on the device. Use a portable backup with media to move those files.

[Previous email setup for 4.0.1](https://github.com/XxThe-CryomancerxX/slasher-android/blob/slasher-4.0.1-preview/docs/PYTHONANYWHERE-SETUP.md)
