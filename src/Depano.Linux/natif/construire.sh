#!/bin/sh
# À lancer sur Debian 11 : la bibliothèque obtenue fonctionne sur toutes les versions plus récentes.
# apt install gcc libvpx-dev
set -e
cd "$(dirname "$0")"
gcc -O3 -Wall -Werror -fPIC -shared -fvisibility=hidden -o libdepanovp8.so depanovp8.c \
    -Wl,--exclude-libs,ALL -Wl,-z,defs -l:libvpx.a -lm -lpthread
strip --strip-unneeded libdepanovp8.so
