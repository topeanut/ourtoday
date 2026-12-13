"use client";

import { useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import useSWR from "swr";
import { api, errorMessage, fetcher } from "@/lib/api";
import { isApp } from "@/lib/native";
import { goBack } from "@/lib/nav";
import { getPushState, openNotificationSettings, requestPushPermission, type PushState } from "@/lib/push";
import type { Settings } from "@/lib/types";
import { PageHeader } from "@/components/AppShell";
import { BackIcon } from "@/components/Icons";
import { useToast } from "@/components/Toast";
import { Button, Card, IconButton, Spinner, Toggle } from "@/components/ui";

type SettingKey = keyof Settings;

/** 화면에 보이는 순서. hint 는 언제 오는지 헷갈릴 만한 것만 */
const ITEMS: { key: SettingKey; label: string; hint?: string }[] = [
  { key: "notifyPartnerPost", label: "상대가 기록을 남기면" },
  { key: "notifyComment", label: "댓글이 달리면", hint: "내 기록, 또는 내가 댓글 단 기록에 상대가 댓글을 달 때" },
  { key: "notifyReaction", label: "내 기록에 반응하면" },
  { key: "notifyCalendarMemo", label: "상대가 캘린더 메모를 남기면" },
  { key: "notifyMemoryToday", label: "작년 오늘", hint: "매일 저녁 8시, 지난 오늘의 기록이 있을 때" },
];

export default function NotificationSettingsPage() {
  const router = useRouter();
  const toast = useToast();
  const settings = useSWR<Settings>("/users/me/settings", fetcher);
  const [push, setPush] = useState<PushState | null>(null);
  const [pushBusy, setPushBusy] = useState(false);

  useEffect(() => {
    void getPushState().then(setPush);
  }, []);

  const askPush = async () => {
    if (pushBusy) return;
    setPushBusy(true);
    const s = await requestPushPermission();
    setPushBusy(false);
    setPush(s);
    if (s.permission === "granted") toast("알림을 켰어요");
  };

  const updateSetting = async (patch: Partial<Settings>) => {
    if (!settings.data) return;
    const next = { ...settings.data, ...patch };
    settings.mutate(next, { revalidate: false });
    try {
      await api("/users/me/settings", { method: "PATCH", body: patch });
    } catch (e) {
      settings.mutate();
      toast(errorMessage(e));
    }
  };

  const granted = push?.supported && push.permission === "granted";

  return (
    <>
      <PageHeader
        title="알림 설정"
        left={
          <IconButton onClick={() => goBack(router, "/me")} label="뒤로" className="-ml-2.5">
            <BackIcon />
          </IconButton>
        }
      />
      <div className="mx-auto flex max-w-2xl flex-col gap-4 px-4 pb-10 md:px-8">
        {push && !granted && (
          <Card>
            {!push.supported ? (
              <p className="text-sm text-sub">
                {isApp() ? "앱을 최신 버전으로 업데이트하면 알림을 받을 수 있어요" : "알림은 앱에서 받을 수 있어요"}
              </p>
            ) : push.permission === "denied" ? (
              <div className="flex items-center justify-between gap-3">
                <p className="text-sm text-sub">휴대폰 설정에서 알림이 꺼져 있어요</p>
                <Button variant="soft" className="h-9 shrink-0 px-4 text-sm" onClick={openNotificationSettings}>
                  설정 열기
                </Button>
              </div>
            ) : (
              <div className="flex items-center justify-between gap-3">
                <p className="text-sm text-sub">알림을 켜면 상대 소식을 바로 받아요</p>
                <Button variant="soft" className="h-9 shrink-0 px-4 text-sm" loading={pushBusy} onClick={askPush}>
                  알림 받기
                </Button>
              </div>
            )}
          </Card>
        )}

        <Card>
          {settings.data ? (
            <div className="flex flex-col divide-y divide-line">
              {ITEMS.map(({ key, label, hint }) => (
                <label key={key} className="flex items-center justify-between gap-3 py-3">
                  <span className="min-w-0">
                    <span className="block">{label}</span>
                    {hint && <span className="block text-xs text-sub">{hint}</span>}
                  </span>
                  {/* 새 항목을 모르는 예전 API 가 잠깐 응답해도 꺼진 것처럼 보이지 않게 기본값(켜짐) */}
                  <Toggle label={label} checked={settings.data![key] ?? true} onChange={(v) => updateSetting({ [key]: v })} />
                </label>
              ))}
            </div>
          ) : settings.error ? (
            <p className="text-sm text-sub">설정을 불러오지 못했어요. 잠시 후 다시 시도해 주세요</p>
          ) : (
            <Spinner />
          )}
        </Card>
      </div>
    </>
  );
}
