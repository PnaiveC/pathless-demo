<script setup lang="ts">
// Deterministic silhouettes keep the tree line still across re-renders.
function forest(n: number, size: number, ground: (x: number) => number) {
  let seed = n
  function rand() { seed = seed * 16807 % 2147483647; return seed / 2147483647 }
  return Array.from({ length: n }, (_, i) => {
    const x = Math.round((i + rand()) * 840 / n) - 20
    const height = size * (.2 + .8 * rand())
    return 'translate(' + x + ' ' + Math.round(ground(x) + 9) + ') scale(' + height.toFixed(2) + ')'
  })
}
const far = forest(230, .27, x => 367 - .17*x + 15*Math.sin(x/66))
const near = forest(120, .61, x => 319 + .22*x + 14*Math.sin(x/89))
const front = forest(62, 1.42, x => 635 - .29*x + 12*Math.sin(x/70))
</script>

<template>
  <svg class="ridge" viewBox="0 0 800 600" preserveAspectRatio="xMidYMid slice" aria-hidden="true">
    <defs>
      <linearGradient id="dawn" x2="0" y2="1">
        <stop stop-color="#aacfc9"/><stop offset=".43" stop-color="#fff0cb"/><stop offset="1" stop-color="#edc09b"/>
      </linearGradient>
      <path id="fir" d="M-1 0v-16l-19 3 10-10-7 1 9-12-7 3 9-14-6 3 7-14-4 2 6-14-3 2 6-26 5 24-2-1 6 15-4-2 7 14-5-3 8 13-7-2 10 12-7-1 9 10-19-3V0Z"/>
      <filter id="grain"><feTurbulence type="fractalNoise" baseFrequency=".55" numOctaves="3" stitchTiles="stitch"/></filter>
    </defs>
    <path fill="url(#dawn)" d="M0 0h800v600H0z"/>
    <circle cx="499" cy="190" r="71" fill="#fffbe7"/>
    <g fill="none" stroke="#345552" stroke-width="2" stroke-linecap="round">
      <path d="M316 139q9-2 14 5 3-9 14-11M353 112q6-1 10 4 3-7 10-8M364 154q6-1 10 4 3-7 10-8"/>
    </g>
    <path fill="#c6c6ab" d="M0 226l143-36 38 14 32-10 89 30 49-21 29 4 52-18 42 25 38 6 118-63 17 5 59-25 94 18v245H0Z"/>
    <path fill="#90b0a0" d="M0 130l97 39 65 6 51 28 49 12 90 46 53-6 36 9 63-24 35-3 81-36 42 3 63-40 75-23v270H0Z"/>
    <path fill="#69988c" d="M0 296l89-13 141-42 75 31 103 22 61-18 90-12 92-42 55-1 94-32v241H0Z"/>
    <g fill="#43796e">
      <path d="M0 367Q45 370 100 365T200 335T300 301T400 296T500 296T600 270T700 234T800 225V510H0Z"/>
      <use v-for="t in far" :key="t" href="#fir" :transform="t"/>
    </g>
    <path fill="#aecbc0" d="M0 351h594l-90 10 147 8-42 8 191 8v144H0Z"/>
    <path fill="#f9e6c0" d="M455 355h91l-48 4 26 3-81 1 51-5zm32 16h71l-45 3 37 3-105 1z"/>
    <g fill="#285c53">
      <path d="M0 314Q80 355 140 362T280 376T420 389T560 437T700 486L800 499V600H0Z"/>
      <use v-for="t in near" :key="t" href="#fir" :transform="t"/>
    </g>
    <path fill="#86a472" d="M0 398Q175 390 335 431T800 467V600H0Z"/>
    <path fill="#537e59" d="M0 474Q248 419 435 474T800 536V600H0Z"/>
    <path fill="#ffe0a6" d="M256 418C625 473 69 468 279 511Q455 542 292 600H136Q423 544 244 522C17 469 591 472 256 418"/>
    <g fill="#113f39">
      <path d="M0 600L220 576Q480 501 600 460T800 370V610H0Z"/>
      <use v-for="t in front" :key="t" href="#fir" :transform="t"/>
      <use href="#fir" transform="translate(74 583) scale(2.6)"/><use href="#fir" transform="translate(13 561) scale(3.3)"/>
    </g>
    <path d="M0 0h800v600H0z" filter="url(#grain)" opacity=".18" style="mix-blend-mode:multiply"/>
  </svg>
</template>

<style>.ridge{display:block;width:100%;height:100%;pointer-events:none}</style>
