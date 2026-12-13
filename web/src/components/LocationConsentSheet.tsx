"use client";

import { useEffect, useState } from "react";
import { LocationTermsBody } from "@/components/LocationTermsBody";
import { CheckIcon } from "@/components/Icons";
import { Button, Pressable, Sheet, SheetActions } from "@/components/ui";
import { isApp } from "@/lib/native";
import { getPushState, openNotificationSettings, requestPushPermission, type PushState } from "@/lib/push";

function Check({ checked, onChange, children }: { checked: boolean; onChange: (v: boolean) => void; children: React.ReactNode }) {
  return (
    <Pressable
      role="checkbox"
      aria-checked={checked}
      onClick={() => onChange(!checked)}
      className="flex w-full items-start gap-3 py-2 text-left"
    >
      <span
        className={`mt-0.5 flex h-5 w-5 shrink-0 items-center justify-center rounded-md border ${checked ? "border-brand bg-brand text-white" : "border-line bg-white"}`}
      >
        {checked && <CheckIcon className="h-3.5 w-3.5" />}
      </span>
      <span className="min-w-0 text-[15px]">{children}</span>
    </Pressable>
  );
}

/** 위치 공유를 켤 때 보여 주는 동의 화면. 켜기를 눌러야 onConfirm 이 호출됨 (서버 요청은 호출한 쪽에서) */
export function LocationConsentSheet({
  open,
  loading,
  initialBatch = false,
  onClose,
  onConfirm,
}: {
  open: boolean;
  loading?: boolean;
  /** 현재 설정된 "30일마다 모아서 받기" 값 (시트를 열 때 체크 상태의 초기값) */
  initialBatch?: boolean;
  onClose: () => void;
  onConfirm: (opts: { termsAgreed: true; ageConfirmed: true; batchNotice: boolean }) => void;
}) {
  const [terms, setTerms] = useState(false);
  const [adult, setAdult] = useState(false);
  const [batch, setBatch] = useState(false);
  const [showTerms, setShowTerms] = useState(false);
  const [push, setPush] = useState<PushState | null>(null);
  const [pushBusy, setPushBusy] = useState(false);
  const [wasOpen, setWasOpen] = useState(open);

  // 열리는 순간에만 선택 초기화 (열려 있는 동안 initialBatch 가 바뀌어도 사용자의 선택을 덮지 않음).
  // effect 대신 렌더 중에 prop 변화를 반영하는 React 권장 패턴
  if (open !== wasOpen) {
    setWasOpen(open);
    if (open) {
      setTerms(false);
      setAdult(false);
      setBatch(initialBatch);
      setShowTerms(false);
    }
  }

  useEffect(() => {
    if (open && isApp()) void getPushState().then(setPush);
  }, [open]);

  const askPush = async () => {
    if (pushBusy) return;
    setPushBusy(true);
    setPush(await requestPushPermission());
    setPushBusy(false);
  };

  const needPush = push !== null && push.supported && push.permission !== "granted";

  return (
    <Sheet open={open} onClose={() => !loading && onClose()} title="위치 공유 켜기">
      <ul className="space-y-1.5 text-[14px] leading-relaxed text-sub">
        <li>연결된 상대에게만 보여요. 둘 다 켜야 서로 볼 수 있어요.</li>
        <li>대략 위치, 상대가 요청하면 3분간 정확한 위치, 하루 경로가 공유돼요.</li>
        <li>언제든 끌 수 있어요. 위치 원본은 90일, 위치를 제공한 기록은 1년 보관돼요.</li>
      </ul>
      <button
        type="button"
        aria-expanded={showTerms}
        onClick={() => setShowTerms((v) => !v)}
        className="mt-2 inline-block min-h-11 text-sm font-semibold text-brand underline"
      >
        {showTerms ? "접기" : "약관 전문 보기"}
      </button>
      {showTerms && (
        <div className="max-h-60 overflow-y-auto rounded-xl border border-line p-3">
          <LocationTermsBody compact />
        </div>
      )}

      <div className="mt-3 border-t border-line pt-2">
        <Check checked={terms} onChange={setTerms}>
          <b className="text-brand">[필수]</b> 위치기반서비스 이용약관에 동의해요
        </Check>
        <Check checked={adult} onChange={setAdult}>
          <b className="text-brand">[필수]</b> 만 14세 이상이에요
        </Check>
        <Check checked={batch} onChange={setBatch}>
          <b className="text-sub">[선택]</b> 위치 제공 내역을 30일마다 모아서 받을게요
        </Check>
        <p className="pl-8 text-xs text-sub">체크하지 않으면 상대가 볼 때마다 알림이 와요.</p>
      </div>

      {needPush && (
        <div className="mt-3 flex items-center justify-between gap-3 rounded-2xl bg-cream px-4 py-3">
          <p className="text-sm text-sub">제공 알림을 받으려면 알림을 켜 주세요</p>
          {push.permission === "denied" ? (
            <Button variant="soft" className="h-9 shrink-0 px-4 text-sm" onClick={openNotificationSettings}>
              설정 열기
            </Button>
          ) : (
            <Button variant="soft" className="h-9 shrink-0 px-4 text-sm" loading={pushBusy} onClick={askPush}>
              알림 켜기
            </Button>
          )}
        </div>
      )}

      <SheetActions>
        <Button loading={loading} disabled={!terms || !adult} onClick={() => onConfirm({ termsAgreed: true, ageConfirmed: true, batchNotice: batch })}>
          켜기
        </Button>
        <Button variant="ghost" className="bg-black/5" disabled={loading} onClick={onClose}>
          취소
        </Button>
      </SheetActions>
    </Sheet>
  );
}
