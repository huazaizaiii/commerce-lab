import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

const services = {
  catalog: 'http://127.0.0.1:8081',
  orders: 'http://127.0.0.1:8082',
  customers: 'http://127.0.0.1:8084',
  inventory: 'http://127.0.0.1:8083',
}
const proxy = Object.fromEntries(
  Object.entries(services).map(([service, fallback]) => [
    `/api/${service}`,
    {
      target: process.env[`${service.toUpperCase()}_API_URL`] || fallback,
      changeOrigin: true,
      rewrite: (path) => path.slice(`/api/${service}`.length),
    },
  ]),
)

export default defineConfig({
  plugins: [react()],
  server: { proxy },
  preview: { proxy },
})
