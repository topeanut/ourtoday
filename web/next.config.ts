import type { NextConfig } from "next";

// 백엔드. 같은 도메인으로 프록시해서 CORS·쿠키 문제 없이 사용
// 서버 주소는 저장소에 두지 않음 → Vercel 환경변수 BACKEND_ORIGIN (로컬 개발은 기본 localhost:8080)
const BACKEND = process.env.BACKEND_ORIGIN ?? (process.env.NODE_ENV === "production" ? undefined : "http://localhost:8080");
if (!BACKEND) throw new Error("BACKEND_ORIGIN 환경변수가 필요합니다 (예: http://<서버IP>:8080)");

const nextConfig: NextConfig = {
  poweredByHeader: false,
  async rewrites() {
    return [
      { source: "/api/:path*", destination: `${BACKEND}/api/:path*` },
      { source: "/oauth2/:path*", destination: `${BACKEND}/oauth2/:path*` },
      { source: "/login/oauth2/:path*", destination: `${BACKEND}/login/oauth2/:path*` },
      // API 문서(Swagger)는 운영에 공개하지 않음 → 로컬 백엔드(localhost:8080/swagger-ui.html)에서 직접 보기
    ];
  },
  async headers() {
    return [
      {
        source: "/:path*",
        headers: [
          // 다른 사이트가 우리 화면을 iframe 에 넣어 클릭을 유도하는 것(clickjacking) 차단
          { key: "X-Frame-Options", value: "DENY" },
          { key: "Content-Security-Policy", value: "frame-ancestors 'none'" },
          // 브라우저가 파일 형식을 멋대로 추측해 스크립트로 실행하지 않게
          { key: "X-Content-Type-Options", value: "nosniff" },
          // 외부 링크로 나갈 때 전체 주소(경로·쿼리) 대신 도메인만 전달
          { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
        ],
      },
    ];
  },
};

export default nextConfig;
