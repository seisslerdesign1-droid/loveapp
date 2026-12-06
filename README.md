# Herz

Tippe aufs Herz, das Handy deines Partners vibriert und zeigt ein Herz, auch bei gesperrtem Bildschirm.

Gekoppelt wird über einen 12-stelligen Code. Die Nachrichten laufen über ntfy.sh (ohne Konto).

## Listen (zweite App)
Im Ordner `liste` liegt die App „Listen“: gemeinsame Listen für zwei Handys, verbunden über einen eigenen 12-stelligen Code.
Beim Anlegen wählt man die Listenart (Namensliste oder Artikelliste mit „− Zahl +“, Zahl direkt eintippbar) und vergibt einen Namen, der oben mittig steht.
Änderungen werden über ntfy.sh (ohne Konto) abgeglichen, solange die App offen ist; beim Öffnen holt sie alles Neue nach.

## APK bauen
Push nach `main` startet den Workflow `APK bauen`. Die fertigen `Herz.apk` und `Listen.apk` liegen danach unter Releases.
Alternativ in Android Studio öffnen und Build > Build APK(s).
