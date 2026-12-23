import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import { defineConfig } from "vitest/config";

const gatewayUrl = process.env.GATEWAY_URL ?? "http://localhost:8080";

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: { port: 5173, proxy: { "/api": gatewayUrl } },
  preview: { port: 4173, proxy: { "/api": gatewayUrl } },
  test: {
    environment: "jsdom",
    setupFiles: "./src/test/setup.ts",
    testTimeout: 20_000,
    include: ["src/**/*.test.{ts,tsx}"],
    coverage: { include: ["src/**/*.{ts,tsx}"], exclude: ["src/test/**", "src/main.tsx"], reporter: ["text-summary", "lcov"] },
  },
});
