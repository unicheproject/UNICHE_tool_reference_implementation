import { createApp } from 'vue'
import './style.css'
import App from './App.vue'
import { initAuth } from './auth'

// Authentication is settled before the app mounts, so no component renders in an unknown state.
const { authenticated, silentCheckFailed } = await initAuth()

createApp(App, { authenticated, silentCheckFailed }).mount('#app')
