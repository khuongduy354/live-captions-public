# Live Captions

Watch a video on Android with a draggable overlay showing speech and an optional translation. A Linux computer on your Tailscale network runs Whisper and Argos translation locally on CPU. The Android APK includes no fixed server address. Choose a server once by importing its settings file.

Supports English, Vietnamese, Japanese and Mandarin Chinese. Choose a fixed video language for best reliability, or use Auto-detect. Translation between two non-English languages uses English as an intermediate step.

## Run a server

Use a Linux computer with Tailscale connected, Python 3, uv, OpenSSL, curl and unzip. Allow the phone to reach the computer on TCP ports 8765 and 8766 through Tailscale. The server has no separate password. Every peer allowed to reach the caption endpoint can submit audio. Keep both ports private to your trusted devices.

    git clone https://github.com/khuongduy354/live-captions-public.git ~/.local/share/live-captions
    cd ~/.local/share/live-captions
    ./setup.sh
    .venv/bin/python api.py

Setup prints the settings download URL. It creates a certificate for the machine's Tailscale IPv4 address, installs Python dependencies and downloads [Whisper small](https://huggingface.co/Systran/faster-whisper-small) and six [Argos translation packages](https://github.com/argosopentech/argospm-index). Model downloads total roughly 900 MB. Keep server.key private. If the address changes, back up and move both server.crt and server.key out of the folder, rerun setup and reimport the settings.

For automatic startup, stop the foreground process and install the user unit from the checkout above.

    mkdir -p ~/.config/systemd/user
    cp live-captions.service ~/.config/systemd/user/
    systemctl --user daemon-reload
    systemctl --user enable --now live-captions.service

The user service starts at login unless user lingering is enabled. Speech and translation models load on demand and unload after five idle minutes. For desktop playback on X11, install Tk and parec, then run `.venv/bin/python desktop.py`.

## Connect Android

1. Connect Android 10 or newer to the same Tailscale network. Install LiveCaptions.apk from [Releases](https://github.com/khuongduy354/live-captions-public/releases/latest).
2. On the phone, open the URL printed by setup, formatted as `http://<server-tailscale-ip>:8766/server.json`. This download uses HTTP inside Tailscale. It contains the server address and public certificate. Only use settings downloaded from your own server.
3. Tap **Import server settings**, choose the downloaded JSON file and check the address before saving. Import again to switch servers.
4. Choose languages and tap **Start captions**. Grant audio and overlay permissions. Approve Android's screen capture prompt for each session. Choose the entire screen if prompted.
5. Play a video. Drag the overlay vertically. Stop capture from the app or service notification.

The app captures eligible playback audio only. It sends no microphone audio or screen images. Other playing apps may also be audible. Android and individual apps can block capture. Expect a few seconds of delay. Short clips and noisy audio can confuse language detection. Physical Android playback testing remains pending.

## API

POST raw mono 16 kHz signed little-endian 16-bit PCM to `/v1/caption` over HTTPS. Use the server certificate for TLS verification. Each request accepts up to eight seconds. Android sends up to three seconds of new audio and, in Auto-detect mode, up to five seconds of prior audio. The optional context query parameter counts prefix bytes used only for detection.

    curl --cacert server.crt -H 'Content-Type: application/octet-stream' \
      --data-binary @clip.pcm "https://$(tailscale ip -4):8765/v1/caption?src=auto&dst=vi"

Use en, vi, ja or zh. The source also accepts auto and the target accepts off. JSON responses include language, text and translation. A busy worker returns HTTP 429. The service does not log transcripts or save incoming audio.

## Build Android

Use JDK 17, Android SDK platform 35, Build Tools 35.0.0, zip and OpenSSL. Set JAVA_HOME and ANDROID_HOME, then run `android/build.sh`. The first local build generates a signing key and password file under android/. Keep both private. Updates require the same signing key.

To check server validation after setup, run the following from the repository root.

    mkdir -p build
    javac --release 8 -d build android/Server.java tests/ServerTest.java
    java -cp build local.fedora.captions.ServerTest server.crt "$(tailscale ip -4)"
