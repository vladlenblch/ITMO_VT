import { createApp } from 'vue'
import App from './App.vue'
import '@fontsource-variable/inter'
import './style.css'
createApp(App).mount('#app')
document.addEventListener('keydown', () => document.body.classList.add('keyboard'))
document.addEventListener('pointerdown', () => document.body.classList.remove('keyboard'))
