import { env } from 'node:process'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

export default defineConfig(({ command }) => {
  if (command === 'build') return { plugins: [react()] }

  const port = env.GYM_API_PORT ?? '8080'
  if (!/^\d{1,5}$/.test(port) || Number(port) < 1024 || Number(port) > 65535) {
    throw new Error('GYM_API_PORT must be a local backend port between 1024 and 65535.')
  }

  return {
    plugins: [react()],
    server: {
      proxy: {
        '^/api(?:/|$)': { target: 'http://127.0.0.1:' + port },
      },
    },
  }
})
