<script setup>
defineProps(['kind']);
</script>
<template>
  <svg class="silicon" viewBox="0 0 300 236" aria-hidden="true">
    <defs>
      <linearGradient id="ceramic" x2="1" y2=".6">
        <stop stop-color="#797c83" />
        <stop offset=".23" stop-color="#363941" />
        <stop offset=".57" stop-color="#191a1e" />
        <stop offset="1" stop-color="#42464e" />
      </linearGradient>
      <linearGradient id="edge" x2="1" y2=".2">
        <stop stop-color="#6c7076" />
        <stop offset=".43" stop-color="#e1e3e5" />
        <stop offset=".49" stop-color="#33353b" />
        <stop offset=".87" stop-color="#090b0d" />
        <stop offset="1" stop-color="#777b80" />
      </linearGradient>
      <linearGradient id="wafer" x1="0" y1="0" x2=".95" y2="1">
        <stop stop-color="#101536" />
        <stop offset=".24" stop-color="#215ee3" />
        <stop offset=".42" stop-color="#69dbfc" />
        <stop offset=".56" stop-color="#6653d6" />
        <stop offset=".78" stop-color="#282785" />
        <stop offset="1" stop-color="#050d39" />
      </linearGradient>
      <pattern id="contacts" width="5" height="5" patternUnits="userSpaceOnUse">
        <circle cx="2" cy="2" r="1" fill="#d3bd85" />
      </pattern>
      <pattern id="cores" width="14" height="20" patternUnits="userSpaceOnUse">
        <path fill="#030827" fill-opacity=".52" d="M0 0h13v9H0zM0 10h13v8H0z" />
        <path
          stroke="#bce6ff"
          stroke-width=".45"
          opacity=".8"
          d="M1 1h10M1 3h7M1 5h10M1 7h6M2 12v5m2-5v5m2-5v5m2-5v5m2-5v5"
        />
      </pattern>
      <pattern id="caps" width="8" height="12" patternUnits="userSpaceOnUse">
        <rect width="5" height="9" rx="1" fill="#d6d3c6" />
        <path fill="#706759" d="M0 2h5v5H0z" />
      </pattern>
      <g id="die">
        <rect x="-100" y="-89" width="200" height="200" rx="9" fill="#0f1215" />
        <rect x="-100" y="-92" width="200" height="200" rx="9" fill="url(#edge)" />
        <rect x="-100" y="-100" width="200" height="200" rx="9" fill="url(#ceramic)" stroke="#858991" />
        <rect x="-96" y="-96" width="192" height="192" rx="7" fill="url(#contacts)" />
        <rect x="-89" y="-89" width="178" height="178" rx="5" fill="#24272e" />
        <g v-for="a in [0, 90, 180, 270]" :key="a" :transform="'rotate(' + a + ')'">
          <rect x="-64" y="-84" width="126" height="10" fill="url(#caps)" />
          <circle cx="-79" cy="-79" r="4" fill="#cfb684" />
          <circle cx="-79" cy="-79" r="2" fill="#262931" />
        </g>
        <rect x="-69" y="-69" width="138" height="138" rx="3" fill="url(#edge)" stroke="#a9acb4" />
        <rect x="-65" y="-65" width="130" height="130" rx="2" fill="url(#wafer)" />
        <rect x="-64" y="-64" width="128" height="128" fill="url(#cores)" />
        <path stroke="#14182a" stroke-width="3" d="M-65 0H65M0-65V65" />
        <path v-if="kind === 'cpu'" fill="url(#edge)" stroke="#fff" d="M-60-60H60V60H-60Z" />
        <path fill="#ffd974" d="M-96 94v-9l9 9Z" />
      </g>
    </defs>
    <g transform="translate(150 112) scale(1 .73) rotate(-32)">
      <use v-if="kind !== 'cluster'" href="#die" />
      <g v-else transform="scale(.55)">
        <use href="#die" x="-100" y="-100" />
        <use href="#die" x="106" y="-100" />
        <use href="#die" x="-100" y="106" />
        <use href="#die" x="106" y="106" />
      </g>
    </g>
  </svg>
</template>
