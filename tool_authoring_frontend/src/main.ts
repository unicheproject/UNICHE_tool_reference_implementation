import { createApp } from 'vue'
import './style.css'
import App from './App.vue'
import { initAuth } from './platform/auth'
import { createAppRouter } from './router'

// Authentication is settled before the app mounts, so no component renders in an unknown state.
// The router is created afterwards: by then the login redirect's parameters are gone from the
// address, and what is left is the page the user asked for.
const { authenticated, silentCheckFailed } = await initAuth()

createApp(App, { authenticated, silentCheckFailed }).use(createAppRouter()).mount('#app')
