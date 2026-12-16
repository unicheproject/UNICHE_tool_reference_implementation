import vue from '@vitejs/plugin-vue'
import { defineConfig } from 'vite'

// The dev server runs in a container behind Traefik, which forwards the public hostname.
// Vite refuses requests for a Host it was not told about, so compose passes that hostname in.
const allowedHost = process.env.DEV_SERVER_ALLOWED_HOST

// https://vite.dev/config/
export default defineConfig({
  plugins: [vue()],
  server: {
    host: true,
    port: 5173,
    strictPort: true,
    allowedHosts: allowedHost ? [allowedHost] : [],
  },
})
