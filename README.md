# Files

Schlichte Dateiablage für Android: Handy-Speicher und HiDrive (eigener Benutzerbereich) in einer App.
Ohne Werbung, ohne Tracking, auf Deutsch.

- Startseite: Suche, Dokumente/Bilder/Videos (Musik nur, wenn vorhanden), HiDrive-Ordner, Downloads, Handy-Speicher, Aufräumen, Papierkorb
- Systemordner, Alarme, Klingel- und Benachrichtigungstöne sind ausgeblendet
- HiDrive: direkter Zugriff auf alle Ordner plus Abgleich ausgewählter Ordner (Handy-Ordner „HiDrive“), bei Konflikten bleiben beide Fassungen erhalten
- Papierkorb (30 Tage) mit „Rückgängig“
- Suchleiste als Widget für den Startbildschirm: öffnet Google-Ergebnisse in Firefox, ohne Vorschläge und Verlauf (Erlaubnis „Über anderen Apps einblenden“ nötig)

Gebaut wird die APK über GitHub Actions („APK bauen“). Bibliotheken: AndroidX/Jetpack Compose, OkHttp, Coil (alle Apache-2.0).
Zugangsdaten werden nur verschlüsselt auf dem Handy gespeichert, nie im Code.

Der Signierschlüssel und der HiDrive-Schlüssel liegen nicht im Projekt, sondern als GitHub-Geheimnisse (FILES_KEYSTORE_B64, FILES_KEYSTORE_PASSWORD, HIDRIVE_CLIENT_SECRET).
