#!/bin/bash
# Arma la carpeta web de la app Android (assets/web)
cd "$(dirname "$0")"
W=app/src/main/assets/web
mkdir -p $W/fonts
cp websrc/index.html websrc/app.css $W/
cp ../app/web/viewer.html ../app/web/viewer.js $W/
cp ../fonts/{Ubuntu-Light,Ubuntu-Regular,Ubuntu-Medium,Ubuntu-Bold,Montserrat-Bold,Montserrat-ExtraBold}.ttf $W/fonts/
cp ../app/icono.png $W/
npx esbuild websrc/app.js --bundle --minify --format=iife --target=chrome90 --outfile=$W/app.js --log-level=warning
