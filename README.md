# MeowPDA

Personal companion app for MeowStreets.

- **Stats**: bars with live "full in" countdowns, cooldowns, status, unread Mews.
- **Alerts**: notification when energy or nerve is full (exact alarm at `full_at` + 15-minute background check).
- **Game**: the game in a WebView with MeowStreets Lite built in.

Reads only the official read-only API with your own key. It never plays for you.

Every push to `main` builds a signed APK and attaches it to a new Release.
