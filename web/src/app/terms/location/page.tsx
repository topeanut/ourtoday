import { notFound } from "next/navigation";
import type { Metadata } from "next";
import { LocationTermsBody } from "@/components/LocationTermsBody";
import { LOCATION_SHARING_ENABLED } from "@/lib/features";

export const metadata: Metadata = { title: "위치기반서비스 이용약관" };

/** 위치기반서비스 이용약관 (공개, 로그인 없이 열람). 위치 공유 스위치가 꺼져 있으면 없는 페이지 */
export default function LocationTermsPage() {
  if (!LOCATION_SHARING_ENABLED) notFound();
  return (
    <main className="mx-auto w-full max-w-2xl px-5 pb-16 pt-8">
      <h1 className="mb-6 text-xl font-bold">오늘의 우리 위치기반서비스 이용약관</h1>
      <LocationTermsBody />
    </main>
  );
}
