import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
export default defineConfig({
  // O VYBE é servido em https://host/vybe — o build precisa gerar URLs
  // relativas a esse subcaminho (assets, favicon, logo).
  base: process.env.VYBE_WEB_BASE || '/vybe/',
  plugins: [react()],
  server: { proxy: { '/vybe/api': 'http://localhost:3000' } },
});
