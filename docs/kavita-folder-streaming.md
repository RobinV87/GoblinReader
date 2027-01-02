# Kavita folder streaming

From Sources > Kavita, connect using a Kavita auth key (Kavita user settings > 3rd Party Clients). Remember login is optional and uses the existing Android Keystore-backed store. Private IPv4 HTTP requires explicit existing GoblinGuard consent; HTTPS remains recommended. The server must be reachable over the LAN, VPN or configured HTTPS connection.

Browse the server's virtual libraries, series and multi-issue volumes. Loose/special issues and single-issue volumes appear directly. Tap a comic to stream page-by-page using the existing bounded private cache; use Download to import a local copy for offline reading. Known EPUB/PDF entries keep the existing download path. Password-only connections retain browsing and downloads but require reconnecting with an auth key for streaming.

The active session, folder history, search and scroll position stay in memory while navigating to and from the comic reader. They are never serialized with credentials to saved instance state. Disconnect or Forget saved login clears the active browser. Existing offline imports, backups and network security policy are unchanged.

This is a virtual catalogue view (as in CDisplayEx with Kavita), not the raw NAS filesystem. Collections, reading-list roots, thumbnails and full offline catalogue sync are outside this update. Real server acceptance checks: connect from LAN, open library and series, open a multi-issue volume and a loose issue, stream multiple pages without importing the archive, return to the same folder and scroll position, test explicit offline download, and verify password/HTTP consent behavior. Test the installed server's API compatibility before release.
