"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { MapPin, CloseIcon, SearchIcon } from "./Icons";
import { Pressable } from "./ui";
import {
  loadKakaoMap,
  type PickedLocation,
  type KakaoMapInstance,
  type KakaoMarkerInstance,
  type KakaoMaps,
  type KakaoPlaceResult,
} from "@/lib/kakaoMap";

export type { PickedLocation };

interface Props {
  value: PickedLocation | null;
  onChange: (v: PickedLocation | null) => void;
}

/** 서울시청 */
const DEFAULT_CENTER = { lat: 37.5665, lng: 126.978 };
/** 검색 결과는 몇 개만 보여 줌 (목록이 길면 지도가 화면 밖으로 밀려남) */
const SEARCH_SIZE = 5;

export function LocationPicker({ value, onChange }: Props) {
  const boxRef = useRef<HTMLDivElement>(null);
  const mapsRef = useRef<KakaoMaps | null>(null);
  const mapRef = useRef<KakaoMapInstance | null>(null);
  const markerRef = useRef<KakaoMarkerInstance | null>(null);
  const onChangeRef = useRef(onChange);
  const valueRef = useRef(value);
  const [ready, setReady] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [query, setQuery] = useState("");
  const [results, setResults] = useState<KakaoPlaceResult[] | null>(null);
  const [searching, setSearching] = useState(false);
  /** 늦게 도착한 이전 검색 응답이 새 결과를 덮지 않도록 */
  const searchSeq = useRef(0);

  useEffect(() => {
    onChangeRef.current = onChange;
    valueRef.current = value;
  });

  /** 좌표 -> 장소명 -> onChange. 변환 실패해도 좌표는 유지 */
  const pick = useCallback((lat: number, lng: number) => {
    const maps = mapsRef.current;
    const fallback = "선택한 위치";
    const emit = (placeName: string) => onChangeRef.current({ lat, lng, placeName });
    if (!maps) return emit(fallback);
    try {
      new maps.services.Geocoder().coord2Address(lng, lat, (result, status) => {
        if (status !== maps.services.Status.OK || !result[0]) return emit(fallback);
        const { road_address: road, address } = result[0];
        emit(road?.building_name || road?.address_name || address?.address_name || fallback);
      });
    } catch {
      emit(fallback);
    }
  }, []);

  // SDK 로드 + 지도 생성 (한 번)
  useEffect(() => {
    let cancelled = false;
    loadKakaoMap()
      .then((maps) => {
        if (cancelled || !boxRef.current) return;
        mapsRef.current = maps;
        const start = valueRef.current ?? DEFAULT_CENTER;
        const center = new maps.LatLng(start.lat, start.lng);
        const map = new maps.Map(boxRef.current, { center, level: 3 });
        const marker = new maps.Marker({ position: center, draggable: true });
        if (valueRef.current) marker.setMap(map);
        maps.event.addListener(map, "click", (e) => {
          marker.setPosition(e.latLng);
          marker.setMap(map);
          setResults(null);
          pick(e.latLng.getLat(), e.latLng.getLng());
        });
        maps.event.addListener(marker, "dragend", () => {
          const p = marker.getPosition();
          pick(p.getLat(), p.getLng());
        });
        mapRef.current = map;
        markerRef.current = marker;
        setReady(true);
      })
      .catch(() => {
        if (!cancelled) setNotice("지도를 불러오지 못했어요. 잠시 후 다시 시도해 주세요");
      });
    return () => {
      cancelled = true;
    };
  }, [pick]);

  // value 변경(현재 위치·지우기·외부 변경)을 지도에 반영
  useEffect(() => {
    const maps = mapsRef.current;
    const map = mapRef.current;
    const marker = markerRef.current;
    if (!ready || !maps || !map || !marker) return;
    if (!value) return marker.setMap(null);
    const pos = new maps.LatLng(value.lat, value.lng);
    marker.setPosition(pos);
    marker.setMap(map);
    map.setCenter(pos);
  }, [value, ready]);

  /** 지금 보고 있는 지도 중심을 기준으로 장소 검색 */
  const search = () => {
    const keyword = query.trim();
    const maps = mapsRef.current;
    const map = mapRef.current;
    if (!keyword || !maps || !map) return;
    setNotice(null);
    setSearching(true);
    const seq = ++searchSeq.current;
    const done = (list: KakaoPlaceResult[], message: string | null) => {
      if (seq !== searchSeq.current) return;
      setSearching(false);
      setResults(list);
      setNotice(message);
    };
    try {
      new maps.services.Places().keywordSearch(
        keyword,
        (data, status) => {
          if (status === maps.services.Status.OK) return done(data.slice(0, SEARCH_SIZE), null);
          if (status === maps.services.Status.ZERO_RESULT) return done([], "검색 결과가 없어요. 다른 이름으로 찾아보세요");
          done([], "검색하지 못했어요. 잠시 후 다시 시도해 주세요");
        },
        { location: map.getCenter(), size: SEARCH_SIZE },
      );
    } catch {
      done([], "검색하지 못했어요. 잠시 후 다시 시도해 주세요");
    }
  };

  /** 검색 결과 선택: 주소 변환 없이 장소 이름을 그대로 씀 */
  const choose = (place: KakaoPlaceResult) => {
    const lat = Number(place.y);
    const lng = Number(place.x);
    if (!Number.isFinite(lat) || !Number.isFinite(lng)) return;
    setResults(null);
    setNotice(null);
    onChangeRef.current({ lat, lng, placeName: place.place_name });
  };

  const useCurrent = () => {
    setNotice(null);
    setResults(null);
    if (!navigator.geolocation) {
      setNotice("현재 위치를 쓸 수 없어요. 지도를 눌러 직접 선택해 주세요");
      return;
    }
    setBusy(true);
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        setBusy(false);
        pick(pos.coords.latitude, pos.coords.longitude);
      },
      () => {
        setBusy(false);
        setNotice("현재 위치를 가져오지 못했어요. 지도를 눌러 직접 선택해 주세요");
      },
      { enableHighAccuracy: false, timeout: 10000, maximumAge: 60000 },
    );
  };

  return (
    <div className="flex flex-col gap-2">
      {/* 글쓰기 form 안에 있으므로 form 을 중첩하지 않고 엔터를 직접 처리 (엔터가 기록 저장으로 이어지지 않게) */}
      <div className="flex items-center gap-2">
        <div className="relative min-w-0 flex-1">
          <SearchIcon className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-sub" />
          <input
            type="search"
            enterKeyHint="search"
            value={query}
            onChange={(e) => {
              setQuery(e.target.value);
              if (!e.target.value.trim()) setResults(null);
            }}
            onKeyDown={(e) => {
              if (e.key !== "Enter" || e.nativeEvent.isComposing) return;
              e.preventDefault();
              search();
            }}
            placeholder="장소 이름이나 주소로 찾기"
            aria-label="장소 검색"
            className="h-10 w-full rounded-full border border-line bg-white pl-9 pr-3 text-sm outline-none transition placeholder:text-sub focus:border-brand focus:ring-4 focus:ring-brand/15"
          />
        </div>
        <Pressable
          onClick={search}
          disabled={!ready || searching || !query.trim()}
          className="flex h-10 shrink-0 items-center rounded-full bg-brand-soft px-4 text-sm font-medium text-brand-strong active:bg-brand-soft/70 disabled:opacity-50"
        >
          {searching ? "찾는 중..." : "검색"}
        </Pressable>
      </div>
      {results && results.length > 0 && (
        <ul className="overflow-hidden rounded-2xl border border-line bg-white" aria-label="검색 결과">
          {results.map((place) => (
            <li key={place.id} className="border-b border-line last:border-b-0">
              <Pressable
                press="dim"
                onClick={() => choose(place)}
                className="flex w-full flex-col items-start px-4 py-2.5 text-left hover:bg-black/5"
              >
                <span className="text-sm font-medium">{place.place_name}</span>
                <span className="text-xs text-sub">{place.road_address_name || place.address_name}</span>
              </Pressable>
            </li>
          ))}
        </ul>
      )}
      <div className="flex items-center gap-2">
        <Pressable
          onClick={useCurrent}
          disabled={busy}
          className="flex h-9 items-center gap-1 rounded-full bg-brand-soft px-3 text-sm font-medium text-brand-strong active:bg-brand-soft/70 disabled:opacity-50"
        >
          <MapPin className="h-4 w-4" />
          {busy ? "찾는 중..." : "현재 위치"}
        </Pressable>
        {value && (
          <Pressable
            press="dim"
            onClick={() => {
              setNotice(null);
              onChange(null);
            }}
            className="flex h-9 items-center gap-1 rounded-full px-3 text-sm text-sub hover:bg-black/5"
          >
            <CloseIcon className="h-4 w-4" />
            지우기
          </Pressable>
        )}
      </div>
      <div ref={boxRef} className="h-56 w-full overflow-hidden rounded-2xl bg-black/5" />
      {value && <p className="text-sm font-medium">{value.placeName}</p>}
      {!value && !notice && <p className="text-xs text-sub">장소를 검색하거나 지도를 눌러 선택하세요</p>}
      {notice && <p className="text-xs text-sub">{notice}</p>}
    </div>
  );
}
