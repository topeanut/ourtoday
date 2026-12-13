"use client";

import { useRouter } from "next/navigation";
import { useCallback, useEffect, useRef, useState } from "react";
import useSWR from "swr";
import { PageHeader } from "@/components/AppShell";
import { BackIcon } from "@/components/Icons";
import { useToast } from "@/components/Toast";
import { Button, Card, Confirm, Empty, IconButton, PageSpinner, Pressable } from "@/components/ui";
import { errorMessage } from "@/lib/api";
import { addDays, formatDay, todayKst } from "@/lib/date";
import { loadKakaoMap, type KakaoMapInstance, type KakaoMaps, type KakaoPolylineInstance } from "@/lib/kakaoMap";
import { deleteAllMyTrack, deleteMyTrackDay, getMyTrack, getMyTrackDates, type LatLng } from "@/lib/location";
import { goBack } from "@/lib/nav";

const CENTER: LatLng = { lat: 37.5665, lng: 126.978 };

export default function LocationHistoryPage() {
  const router = useRouter();
  const toast = useToast();
  const boxRef = useRef<HTMLDivElement>(null);
  const mapsRef = useRef<KakaoMaps | null>(null);
  const mapRef = useRef<KakaoMapInstance | null>(null);
  const lineRef = useRef<KakaoPolylineInstance | null>(null);
  const [ready, setReady] = useState(false);
  const [mapError, setMapError] = useState(false);
  const [selected, setSelected] = useState<string | null>(null);
  const [path, setPath] = useState<LatLng[]>([]);
  const [confirm, setConfirm] = useState<"day" | "all" | null>(null);
  const [busy, setBusy] = useState(false);

  const dates = useSWR<string[]>("location-history-dates", async () => {
    const today = todayKst();
    const res = await getMyTrackDates(addDays(today, -365), today);
    return [...res.dates].sort().reverse();
  });
  const first = dates.data?.[0] ?? null;
  const hasDates = first !== null;

  // 지도는 날짜가 있을 때만 만들고 한 번만 생성
  useEffect(() => {
    if (!hasDates) {
      // 목록이 비면 지도 상자가 사라지므로 다음에 새로 만듦
      mapRef.current = null;
      setReady(false);
      return;
    }
    if (mapRef.current) return;
    let cancelled = false;
    loadKakaoMap()
      .then((maps) => {
        if (cancelled || !boxRef.current) return;
        mapsRef.current = maps;
        mapRef.current = new maps.Map(boxRef.current, { center: new maps.LatLng(CENTER.lat, CENTER.lng), level: 5 });
        setReady(true);
      })
      .catch(() => {
        if (!cancelled) setMapError(true);
      });
    return () => {
      cancelled = true;
    };
  }, [hasDates]);

  // 처음엔 가장 최근 날짜 선택
  useEffect(() => {
    if (selected === null && first !== null) setSelected(first);
  }, [first, selected]);

  useEffect(() => {
    if (!selected) return;
    let cancelled = false;
    getMyTrack(selected)
      .then((res) => {
        if (!cancelled) setPath(res.path);
      })
      .catch(() => {
        if (!cancelled) setPath([]);
      });
    return () => {
      cancelled = true;
    };
  }, [selected]);

  useEffect(() => {
    const maps = mapsRef.current;
    const map = mapRef.current;
    if (!ready || !maps || !map) return;
    lineRef.current?.setMap(null);
    lineRef.current = null;
    if (path.length === 0) return;
    map.relayout();
    const pts = path.map((p) => new maps.LatLng(p.lat, p.lng));
    if (pts.length >= 2) {
      const line = new maps.Polyline({ path: pts, strokeWeight: 5, strokeColor: "#ff6b81", strokeOpacity: 0.8 });
      line.setMap(map);
      lineRef.current = line;
    }
    const bounds = new maps.LatLngBounds();
    pts.forEach((p) => bounds.extend(p));
    map.setBounds(bounds);
  }, [ready, path]);

  const run = useCallback(
    async (fn: () => Promise<void>, doneMsg: string) => {
      setBusy(true);
      try {
        await fn();
        setConfirm(null);
        setSelected(null);
        setPath([]);
        await dates.mutate();
        toast(doneMsg);
      } catch (e) {
        toast(errorMessage(e));
      } finally {
        setBusy(false);
      }
    },
    [dates, toast],
  );

  return (
    <>
      <PageHeader
        title="내 지난 경로"
        left={
          <IconButton onClick={() => goBack(router, "/me")} label="뒤로" className="-ml-2.5">
            <BackIcon />
          </IconButton>
        }
      />
      <div className="mx-auto max-w-2xl px-4 pb-10 md:px-8">
        {dates.isLoading ? (
          <PageSpinner />
        ) : dates.error ? (
          <p className="text-sm text-sub">경로를 불러오지 못했어요. 잠시 후 다시 시도해 주세요</p>
        ) : !hasDates ? (
          <Empty title="지난 경로가 없어요" desc="위치 공유를 켜 두면 하루 경로가 여기에 쌓여요" />
        ) : (
          <>
            <div className="-mx-4 flex gap-2 overflow-x-auto px-4 pb-3">
              {(dates.data ?? []).map((d) => (
                <Pressable
                  key={d}
                  onClick={() => setSelected(d)}
                  aria-pressed={selected === d}
                  className={`shrink-0 rounded-full px-4 py-2 text-sm font-medium ${selected === d ? "bg-brand text-white" : "bg-white text-sub"}`}
                >
                  {formatDay(d, true)}
                </Pressable>
              ))}
            </div>
            <div ref={boxRef} className="h-[50vh] min-h-72 w-full overflow-hidden rounded-3xl bg-black/5" />
            {mapError && <p className="mt-2 text-sm text-sub">지도를 불러오지 못했어요. 잠시 후 다시 시도해 주세요</p>}
            {selected && path.length === 0 && <p className="mt-2 text-sm text-sub">이 날은 표시할 경로가 없어요</p>}
            <Card className="mt-4 flex flex-col gap-2">
              <Button variant="soft" disabled={!selected} onClick={() => setConfirm("day")}>
                이 날 경로 지우기
              </Button>
              <Button variant="ghost" className="text-[#d6404e]" onClick={() => setConfirm("all")}>
                내 경로 전부 지우기
              </Button>
            </Card>
          </>
        )}
      </div>
      <Confirm
        open={confirm === "day"}
        title="이 날 경로를 지울까요?"
        desc={
          selected
            ? `${formatDay(selected, true)}의 내 경로가 삭제돼요. 오늘 경로를 지우면 상대 화면의 내 현재 위치도 다음 갱신 때까지 사라져요. 되돌릴 수 없어요.`
            : undefined
        }
        confirmText="지우기"
        danger
        loading={busy}
        onConfirm={() => selected && void run(() => deleteMyTrackDay(selected), "경로를 지웠어요")}
        onClose={() => !busy && setConfirm(null)}
      />
      <Confirm
        open={confirm === "all"}
        title="내 경로를 전부 지울까요?"
        desc="저장된 내 하루 경로가 모두 삭제돼요. 되돌릴 수 없어요."
        confirmText="전부 지우기"
        danger
        loading={busy}
        onConfirm={() => void run(deleteAllMyTrack, "내 경로를 모두 지웠어요")}
        onClose={() => !busy && setConfirm(null)}
      />
    </>
  );
}
