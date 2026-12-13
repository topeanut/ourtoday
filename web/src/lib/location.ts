"use client";

import { useCallback, useEffect, useState } from "react";
import { api } from "./api";
import { getRefreshToken, getToken } from "./auth";
import { isApp, postNative } from "./native";

export interface LatLng {
  lat: number;
  lng: number;
}

export interface Sharing {
  mine: boolean;
  partner: boolean;
  batchNotice?: boolean;
}

export interface SharingOptions {
  /** 켤 때 필수: 위치기반서비스 약관 동의 */
  termsAgreed?: boolean;
  /** 켤 때 필수: 만 14세 이상 확인 */
  ageConfirmed?: boolean;
  /** 제공 내역을 30일 단위로 모아서 통보받기 */
  batchNotice?: boolean;
}

export interface PartnerLocation {
  partnerSharing: boolean;
  latest: LatLng | null;
  capturedAt: string | null;
  preciseActive: boolean;
}

export interface Track {
  path: LatLng[];
  pointCount: number;
}

export const getSharing = () => api<Sharing>("/location/sharing");

export async function setSharing(enabled: boolean, opts?: SharingOptions) {
  const res = await api<Sharing>("/location/sharing", {
    method: "PUT",
    body: { enabled, termsAgreed: opts?.termsAgreed, ageConfirmed: opts?.ageConfirmed, batchNotice: opts?.batchNotice },
  });
  // 서버 반영 성공 후 네이티브에 공유 on/off 알림 (실패해도 토글은 성공 처리)
  if (isApp()) {
    try {
      // 켤 때 기존 로그인 세션 토큰도 네이티브에 전달 (신규 앱 설치 직후 대비)
      if (enabled) {
        const access = getToken();
        const refresh = getRefreshToken();
        if (access && refresh) postNative({ type: "authToken", access, refresh });
      }
      postNative({ type: "locationShare", enabled });
    } catch {
      // 브리지 오류 무시
    }
  }
  return res;
}

/** 위치 동의 철회: 내 위치 기록(원본·경로·제공 확인자료)을 모두 삭제 */
export async function withdrawConsent() {
  await api<void>("/location/consent", { method: "DELETE" });
  // 철회하면 서버가 공유를 끄므로 앱의 위치 수집도 중지
  if (isApp()) {
    try {
      postNative({ type: "locationShare", enabled: false });
    } catch {
      // 브리지 오류 무시
    }
  }
}

/** "항상 허용" 요청 (Android: 시스템 권한창/설정 화면). 앱이 아니면 아무 일도 안 함 */
export function requestBackgroundLocation() {
  if (isApp()) postNative({ type: "locationBackgroundPermission" });
}

/** 네이티브가 보고하는 위치 권한. Android: denied|granted|background, iOS: always|whenInUse|denied|restricted|notDetermined */
export function useLocationAuthorization(active: boolean): string | null {
  const [authorization, setAuthorization] = useState<string | null>(null);
  useEffect(() => {
    if (!active || !isApp()) return;
    const onStatus = (e: Event) => {
      const a = (e as CustomEvent<{ authorization?: string }>).detail?.authorization;
      setAuthorization(typeof a === "string" ? a : null);
    };
    window.addEventListener("ourtoday:locationStatus", onStatus);
    postNative({ type: "locationStatus" });
    return () => window.removeEventListener("ourtoday:locationStatus", onStatus);
  }, [active]);
  return authorization;
}

export interface LocationNotice {
  id: string;
  message: string;
  periodFrom: string | null;
  periodTo: string | null;
  createdAt: string;
}

export const getMyTrack = (date: string) => api<Track>(`/location/my-track?date=${encodeURIComponent(date)}`);

export const getMyTrackDates = (from: string, to: string) =>
  api<{ dates: string[] }>(`/location/my-track/dates?from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}`);

export const deleteMyTrackDay = (date: string) =>
  api<void>(`/location/my-track?date=${encodeURIComponent(date)}`, { method: "DELETE" });

export const deleteAllMyTrack = () => api<void>("/location/my-track/all", { method: "DELETE" });

export const getNotices = () => api<LocationNotice[]>("/location/notices");

export const getPartner = () => api<PartnerLocation>("/location/partner");

export const requestPrecise = () => api<void>("/location/precise", { method: "POST" });

export const releasePrecise = () => api<void>("/location/precise", { method: "DELETE" });

export const getTrack = (date: string) =>
  api<Track>(`/location/track?date=${encodeURIComponent(date)}`);

const NORMAL_INTERVAL_MS = 25000;
const PRECISE_INTERVAL_MS = 7000;

/** active 일 때만 상대 위치를 폴링. precise 면 7초, 아니면 25초 간격 */
export function usePartnerLocation(
  active: boolean,
  precise: boolean,
): { data: PartnerLocation | null; error: unknown; refresh: () => void } {
  const [data, setData] = useState<PartnerLocation | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [tick, setTick] = useState(0);

  useEffect(() => {
    if (!active) return;
    let cancelled = false;

    const load = async () => {
      try {
        const res = await getPartner();
        if (cancelled) return;
        setData(res);
        setError(null);
      } catch (e) {
        if (!cancelled) setError(e);
      }
    };

    void load();
    const id = setInterval(() => void load(), precise ? PRECISE_INTERVAL_MS : NORMAL_INTERVAL_MS);

    return () => {
      cancelled = true;
      clearInterval(id);
    };
  }, [active, precise, tick]);

  const refresh = useCallback(() => setTick((t) => t + 1), []);

  return { data, error, refresh };
}
