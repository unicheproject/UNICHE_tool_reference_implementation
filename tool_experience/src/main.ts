import { createApp } from 'vue'
import './style.css'
import App from './App.vue'
import { router } from './router'

// No authentication to initialise: this app is anonymous.
createApp(App).use(router).mount('#app')
