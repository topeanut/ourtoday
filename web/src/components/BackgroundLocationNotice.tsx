"use client";

import { isApp, isIOSApp } from "@/lib/native";
import { requestBackgroundLocation, useLocationAuthorization } from "@/lib/location";

/**
 * 공유 중인데 위치 권한이 "항상"이 아닐 때 안내 (앱 전용).
 * LOCATION_SHARING_ENABLED 로 감싼 UI 안에서만 렌더할 것
 * Android: 버튼으로 권한 요청/설정 이동. iOS: 설정 이동 브리지가 없어 안내 문구만
 */
export function BackgroundLocationNotice({ sharing }: { sharing: boolean }) {
  const app = isApp();
  const ios = isIOSApp();
  const authorization = useLocationAuthorization(app && sharing);
  if (!app || !sharing || authorization === null) return null;
  const needed = ios ? authorization === "whenInUse" : authorization === "granted";
  if (!needed) return null;
  return (
    <div className="my-2 rounded-xl bg-line/40 px-3 py-3 text-sm">
      <p>앱을 쓰지 않을 때도 위치를 공유하려면 위치 권한을 &apos;항상 허용&apos;으로 바꿔 주세요</p>
      {ios ? (
        <p className="mt-1 text-xs text-sub">설정 &gt; 오늘의 우리 &gt; 위치 &gt; 항상</p>
      ) : (
        <button type="button" className="mt-2 min-h-11 font-bold underline" onClick={requestBackgroundLocation}>
          항상 허용으로 바꾸기
        </button>
      )}
    </div>
  );
}
