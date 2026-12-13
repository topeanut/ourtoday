import { notFound } from "next/navigation";
import { LOCATION_SHARING_ENABLED } from "@/lib/features";
import { LoginGate } from "@/components/LoginGate";

/**
 * 내 지난 경로는 커플 연결이 끊긴 뒤에도 열려야 해서 (main)(커플 필수) 밖에 둠.
 * 위치 공유가 꺼져 있으면 없는 페이지, 로그인만 확인
 */
export default function LocationHistoryLayout({ children }: { children: React.ReactNode }) {
  if (!LOCATION_SHARING_ENABLED) notFound();
  return <LoginGate>{children}</LoginGate>;
}
