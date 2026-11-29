import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import { resolve } from 'node:path'

/**
 * Config SÓ do harness de verificação visual (qa/).
 * Não afeta o build de produção.
 *
 * O alias casa o ESPECIFICADOR do import (`../context/AuthContext`), não o
 * caminho resolvido — é assim que o Vite aplica `resolve.alias`.
 */
export default defineConfig({
  plugins: [react()],
  root: resolve(__dirname),
  resolve: {
    alias: [
      {
        find: /^\.\.\/context\/AuthContext$/,
        replacement: resolve(__dirname, 'auth-stub.tsx'),
      },
      {
        find: /^\.\/supabase$/,
        replacement: resolve(__dirname, 'supabase-stub.ts'),
      },
    ],
  },
  server: { port: 4177, strictPort: true },
})
