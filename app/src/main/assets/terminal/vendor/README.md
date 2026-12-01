# Offline terminal dependencies

The upstream components are xterm.js 5.5.0, FitAddon 0.10.0 and CanvasAddon 0.7.0, all MIT.
Their original LICENSE files are shipped unchanged; THIRD_PARTY_NOTICES.txt
records the corresponding versions.
The checked-in JavaScript is transpiled with esbuild 0.25.12 for Chrome80
so it also parses in Android API30's stock WebView83. The official CanvasAddon replaces the default DOM renderer, which requires
Element.replaceChildren unavailable in WebView83. No custom renderer or
runtime polyfill is included. This transform is performed
when updating vendored dependencies, not during an app build.

`compatibility.json` records upstream versions and SHA-256 digests of the
original and transformed JavaScript. Recreate the assets from the corresponding
npm packages, verify the upstream digests, and run:

```sh
npm exec --yes --package=esbuild@0.25.12 -- esbuild upstream/xterm.js --target=chrome80 --minify --legal-comments=inline --outfile=xterm/xterm.js
npm exec --yes --package=esbuild@0.25.12 -- esbuild upstream/addon-fit.js --target=chrome80 --minify --legal-comments=inline --outfile=fit/addon-fit.js
npm exec --yes --package=esbuild@0.25.12 -- esbuild upstream/addon-canvas.js --target=chrome80 --minify --legal-comments=inline --outfile=canvas/addon-canvas.js
```

Compare the resulting digests with compatibility.json. The runtime still uses
the upstream API and FitAddon; SSH credentials never enter the WebView.
