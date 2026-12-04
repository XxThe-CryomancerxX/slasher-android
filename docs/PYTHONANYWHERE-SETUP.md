# Run Slasher 4.0.1 on PythonAnywhere Beginner

This setup uses one test inbox, a fresh SQLite database and the free HTTPS address from PythonAnywhere. The hosted service only creates accounts for the exact addresses in its recipient list. The Windows server and the public Slasher updater are independent of this preview.

## Create the test app

1. Sign in to your project’s [PythonAnywhere Beginner account](https://www.pythonanywhere.com/pricing/) and [Resend account](https://resend.com/). In Resend, create an API key with **Sending access** and keep it private. For the first test, use the same email you signed up with on Resend. Its `onboarding@resend.dev` sender delivers only to that inbox.
2. In PythonAnywhere, open **Consoles → Bash**. Clone the preview branch and create a private configuration directory. These commands do not contain secrets.

   ```bash
   git clone --depth 1 --branch slasher-4.0.1-preview --single-branch https://github.com/XxThe-CryomancerxX/slasher-android.git ~/slasher-android
   mkdir -p -m 700 ~/.slasher-beta
   chmod 700 ~/.slasher-beta
   touch ~/.slasher-beta/config.json
   chmod 600 ~/.slasher-beta/config.json
   ```

3. Open `~/.slasher-beta/config.json` in your PythonAnywhere **Files** tab (enable hidden files if needed), or use `nano ~/.slasher-beta/config.json` in the Bash console. Paste this JSON, replacing the key and recipient placeholders. Use a lowercase recipient address. Enter the key only on PythonAnywhere.

   ```json
   {
     "api_key": "re_REPLACE_WITH_YOUR_SENDING_KEY",
     "from_email": "onboarding@resend.dev",
     "recipients": ["your-resend-account@example.org"]
   }
   ```

4. In **Web → Add a new web app**, keep your free PythonAnywhere address, choose **Manual configuration**, and choose **Python 3.13**. Open the **WSGI configuration file** linked on the Web tab. Replace its contents with the following.

   ```python
   from pathlib import Path
   import sys

   home = Path.home()
   sys.path.insert(0, str(home / "slasher-android" / "scripts" / "auth-dev"))
   from slasher_hosted import make_application

   application = make_application(home / ".slasher-beta" / "config.json")
   ```

5. Enable **Force HTTPS** on the Web tab and press **Reload**. Open your HTTPS address followed by `/healthz` in a browser. Look for `{"status":"ok","mode":"slasher","accountApi":2}`. If it fails, check the Web tab’s error log and the config file permissions. The health check verifies that the app initialized its database. It does not send mail or verify the Resend key.

See [PythonAnywhere's web app setup](https://help.pythonanywhere.com/pages/WebAppBasics/) and [Force HTTPS settings](https://help.pythonanywhere.com/pages/ForcingHTTPS) for the dashboard screens.

## Test on Android

1. Install the **Slasher-4.0.1-servidor.apk** preview. Open **Configurar servidor** and paste your base address, such as `https://yourname.pythonanywhere.com`, without `/healthz`. Select **Salvar conexão**.
2. Disconnect Tailscale and use Wi-Fi or mobile data. Create an account with the configured inbox and select **Pedir um código a cada novo login**. Verify the signup code, then sign in and confirm the separate login code. Sign out and exercise **Esqueci minha senha** with a test password.
3. Reload the web app and check that the same test account can still sign in. On the free plan, use **Run until…** on the Web tab before each expiry date.

To add testers later, verify a sender domain in Resend, change `from_email` to an address on that domain, and add approved addresses to `recipients` before reloading. The beta permits up to 20 approved addresses and caps outbound mail at five attempts per 15-minute window. If codes stop arriving, check the inbox, spam folder and Resend dashboard, then wait for the next window before retrying.

SQLite and the session signing key live in `~/.slasher-beta`, outside the Git checkout. Back up the database and key privately if you need to preserve these test accounts. The beta starts with a fresh database. To carry playlists or listening history across the switch from Windows, export and import a portable backup. Slasher scopes its local library to the server address and account ID.

If a signup shows the code screen but there is no new email or error, run `python3 ~/slasher-android/scripts/auth-dev/check_hosted_mail.py` in the Bash console. The report shows request counts and whether a signup challenge exists. Mail request counts include requests blocked by the delivery limit. The check reads the database without changing it or sending email, and its output omits addresses, keys and codes.
