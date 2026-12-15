# offline_test

Prova nativa del servizio offline Snapdragon (vedi `docs/snapdragon-offline.md`): apre una sessione, la
configura RAW16 -> YUV, manda un RAW al chip d'immagine e salva l'uscita.

In Termux:

```
pkg install clang
clang -O2 -o offline_test offline_test.c -lbinder_ndk -lnativewindow -llog
su -c "./offline_test mode=1 camera=2"
```
