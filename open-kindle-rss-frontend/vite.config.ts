import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

const backendUrl = process.env.BACKEND_URL ?? 'http://127.0.0.1:8080'

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': { target: backendUrl },
      '/actuator': { target: backendUrl },
    },
  },
  build: {
    // Ant Design is part of the initial bundle for the internal SPA. Route-level
    // splitting will be introduced together with the first feature pages.
    chunkSizeWarningLimit: 800,
  },
})
