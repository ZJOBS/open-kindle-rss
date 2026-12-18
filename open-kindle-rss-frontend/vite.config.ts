import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

const backendUrl = process.env.BACKEND_URL ?? 'http://127.0.0.1:8080'

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    headers: {
      'Referrer-Policy': 'no-referrer',
      'X-Content-Type-Options': 'nosniff',
      'X-Frame-Options': 'DENY',
    },
    proxy: {
      '/api': { target: backendUrl },
      '/actuator': { target: backendUrl },
    },
  },
  build: {
    // Ant Design 属于内部 SPA 的初始打包内容。路由级拆分
    // 将在实现首批功能页面时引入。
    chunkSizeWarningLimit: 800,
  },
})
