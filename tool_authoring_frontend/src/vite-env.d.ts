/// <reference types="vite/client" />

interface ImportMetaEnv {
  readonly VITE_API_BASE_URL: string
  readonly VITE_IDP_URL: string
  readonly VITE_REALM: string
  readonly VITE_CLIENT_ID: string
  readonly VITE_EXPERIENCE_URL: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}
