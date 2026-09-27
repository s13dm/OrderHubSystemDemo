import { defineConfig } from 'vitest/config'
import react from '@vitejs/plugin-react'

// 개발 서버 프록시 설정 — 왜 필요한가:
//   백엔드(Spring, localhost:8082)와 프론트 개발 서버(Vite, localhost:5173)는 포트가 달라
//   브라우저 입장에서는 "서로 다른 origin"이다. 다른 origin끼리는 CORS 설정과 쿠키의
//   SameSite 정책이 얽혀 세션 쿠키(JSESSIONID)와 CSRF 쿠키(XSRF-TOKEN)가 제대로 오가지 않는다.
//   /api 로 시작하는 요청을 Vite가 백엔드로 그대로 전달(proxy)하면, 브라우저는 항상
//   localhost:5173 하나와만 통신하는 것처럼 보여 CORS 설정이 전혀 필요 없어진다.
//   (배포 환경에서는 nginx가 같은 역할을 한다 — 5단계에서 구성 예정)
//   참고: study/study_20260927_2.md "세션 + CSRF + CORS + SameSite"
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://localhost:8082',
        changeOrigin: true,
      },
    },
  },
  test: {
    environment: 'node',
  },
})
