import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  define: { __PATHLESS_AGENT_PORT__: JSON.stringify(Number(process.env.PATHLESS_AGENT_PORT || 17831)) },
  server: {
    host: '127.0.0.1',
    port: Number(process.env.PATHLESS_WEB_PORT || 5173),
    strictPort: true,
    proxy: { '/api': 'http://127.0.0.1:' + (process.env.PATHLESS_API_PORT || '8080') },
  },
})
