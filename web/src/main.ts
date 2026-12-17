import { createApp } from 'vue'
import './workbench.css'
import './studio.css'

const view = new URLSearchParams(window.location.search).get('trial') === 'vue'
  ? import('./components/PracticeLab.vue')
  : import('./App.vue')
view.then(({ default: component }) => createApp(component).mount('#app'))
