import { notFound } from "next/navigation";
import { LOCATION_SHARING_ENABLED } from "@/lib/features";

/** 위치 공유가 꺼져 있으면 /location 은 없는 페이지 */
export default function LocationLayout({ children }: { children: React.ReactNode }) {
  if (!LOCATION_SHARING_ENABLED) notFound();
  return children;
}
