"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import useSWR from "swr";
import { api, errorMessage, fetcher } from "@/lib/api";
import { clearToken, logout } from "@/lib/auth";
import { formatDay, todayKst } from "@/lib/date";
import { uploadProfileImage } from "@/lib/image";
import { getSharing, setSharing, withdrawConsent, type Sharing } from "@/lib/location";
import { LOCATION_SHARING_ENABLED } from "@/lib/features";
import { isApp, openExternal } from "@/lib/native";
import { getPushState, openNotificationSettings, requestPushPermission, type PushState } from "@/lib/push";
import type { CoupleStats, MemberStats, Settings, User } from "@/lib/types";
import { PageHeader } from "@/components/AppShell";
import { BackgroundLocationNotice } from "@/components/BackgroundLocationNotice";
import { LocationConsentSheet } from "@/components/LocationConsentSheet";
import { CameraIcon, ChevronRight } from "@/components/Icons";
import { ProfilePhotoPicker } from "@/components/ProfilePhotoPicker";
import { useSession } from "@/components/Session";
import { useToast } from "@/components/Toast";
import { Avatar, Button, Card, Confirm, DateField, Field, inputClass, Pressable, Sheet, Spinner, Toggle } from "@/components/ui";
import { StatsSkeleton } from "@/components/Skeletons";

export default function MyPage() {
  const { me, partner, couple, refresh } = useSession();
  const toast = useToast();
  const stats = useSWR<CoupleStats>("/couples/me/stats", fetcher);
  const settings = useSWR<Settings>("/users/me/settings", fetcher);
  const sharing = useSWR<Sharing>(LOCATION_SHARING_ENABLED ? "/location/sharing" : null, () => getSharing());

  const [editName, setEditName] = useState(false);
  const [editPhoto, setEditPhoto] = useState(false);
  const [editDate, setEditDate] = useState(false);
  const [confirm, setConfirm] = useState<"break" | "withdraw" | "locWithdraw" | null>(null);
  const [consentOpen, setConsentOpen] = useState(false);
  const [consentBusy, setConsentBusy] = useState(false);
  const [busy, setBusy] = useState(false);
  const [push, setPush] = useState<PushState | null>(null);

  useEffect(() => {
    void getPushState().then(setPush);
  }, []);

  const [pushBusy, setPushBusy] = useState(false);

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
      await api("/users/me/settings", { method: "PATCH", body: next });
    } catch (e) {
      settings.mutate();
      toast(errorMessage(e));
    }
  };

  const toggleSharing = async (enabled: boolean, opts?: { termsAgreed: true; ageConfirmed: true; batchNotice: boolean }): Promise<boolean> => {
    const prev: Sharing = sharing.data ?? { mine: false, partner: false };
    sharing.mutate({ ...prev, mine: enabled }, { revalidate: false });
    try {
      const next = await setSharing(enabled, opts);
      sharing.mutate(next, { revalidate: false });
      return true;
    } catch (e) {
      sharing.mutate(prev, { revalidate: false });
      toast(errorMessage(e));
      return false;
    }
  };

  /** 켤 때는 동의 시트를 먼저 보여 주고, 끌 때는 바로 처리 */
  const onToggleSharing = (v: boolean) => {
    if (v) setConsentOpen(true);
    else void toggleSharing(false);
  };

  const confirmConsent = async (opts: { termsAgreed: true; ageConfirmed: true; batchNotice: boolean }) => {
    setConsentBusy(true);
    const ok = await toggleSharing(true, opts);
    setConsentBusy(false);
    if (ok) setConsentOpen(false);
  };

  const withdrawLocation = async () => {
    setBusy(true);
    try {
      await withdrawConsent();
      await sharing.mutate();
      setConfirm(null);
      toast("위치 기록을 모두 삭제했어요");
    } catch (e) {
      toast(errorMessage(e));
    } finally {
      setBusy(false);
    }
  };

  const exportData = async () => {
    setBusy(true);
    try {
      const { downloadUrl } = await api<{ downloadUrl: string }>("/users/me/export", { method: "POST" });
      toast("내보내기 파일을 만들었어요");
      openExternal(downloadUrl);
    } catch (e) {
      toast(errorMessage(e));
    } finally {
      setBusy(false);
    }
  };

  const danger = async () => {
    setBusy(true);
    try {
      if (confirm === "break") {
        await api("/couples/me", { method: "DELETE" });
        window.location.replace("/onboarding/couple");
      } else {
        await api("/users/me", { method: "DELETE" });
        clearToken();
        window.location.replace("/login");
      }
    } catch (e) {
      toast(errorMessage(e));
      setBusy(false);
    }
  };

  return (
    <>
      <PageHeader title="마이페이지" />
      <div className="mx-auto flex max-w-2xl flex-col gap-4 px-4 pb-10 md:px-8">
        <Card>
          <div className="flex items-center gap-4">
            <div className="flex -space-x-3">
              <Pressable onClick={() => setEditPhoto(true)} className="relative z-10 rounded-full" aria-label="프로필 사진 변경">
                <Avatar name={me.nickname} seed={me.id} src={me.profileImageUrl} size={52} />
                <span className="absolute -bottom-0.5 -left-0.5 flex h-5 w-5 items-center justify-center rounded-full bg-white text-sub shadow-sm ring-1 ring-line">
                  <CameraIcon className="h-3 w-3" />
                </span>
              </Pressable>
              {partner && <Avatar name={partner.nickname} seed={partner.id} src={partner.profileImageUrl} size={52} />}
            </div>
            <div className="min-w-0 flex-1">
              <p className="truncate text-lg font-bold">
                {me.nickname} <span className="text-brand">♥</span> {partner?.nickname}
              </p>
              <Pressable press="none" className="block rounded-lg text-left text-sm text-sub transition active:opacity-60" onClick={() => setEditDate(true)}>
                <b className="text-brand-strong">{stats.data?.couple.daysTogether ?? "-"}일째</b>
                <span className="block text-xs">{formatDay(couple.startedAt, true)}부터</span>
              </Pressable>
            </div>
          </div>
          <div className="mt-4 grid grid-cols-2 gap-2">
            <Button variant="soft" size="sm" onClick={() => setEditName(true)}>
              닉네임 변경
            </Button>
            <Button variant="soft" size="sm" onClick={() => setEditDate(true)}>
              사귄 날짜 변경
            </Button>
          </div>
        </Card>

        <Card>
          <h2 className="mb-4 font-bold">우리의 기록</h2>
          {!stats.data ? (
            <StatsSkeleton />
          ) : (
            <div className="animate-fade">
              <div className="grid grid-cols-[1fr_auto_auto] items-center gap-x-6 gap-y-3 text-sm">
                <span />
                <span className="w-16 text-center text-xs font-semibold text-sub">{me.nickname}</span>
                <span className="w-16 text-center text-xs font-semibold text-sub">{partner?.nickname}</span>
                <StatRow label="전체 기록" pick={(s) => s.totalPosts} unit="개" stats={stats.data} />
                <StatRow label="이번 달" pick={(s) => s.thisMonthPosts} unit="개" stats={stats.data} />
                <StatRow label="연속 기록" pick={(s) => s.consecutiveDays} unit="일" stats={stats.data} highlight />
                <StatRow label="메모·일정" pick={(s) => s.totalMemos} unit="개" stats={stats.data} />
                <StatRow label="남긴 반응" pick={(s) => s.totalReactionsGiven} unit="개" stats={stats.data} />
              </div>
              {stats.data.couple.firstPostDate && (
                <p className="mt-4 border-t border-line pt-4 text-xs text-sub">첫 기록 {formatDay(stats.data.couple.firstPostDate, true)}</p>
              )}
            </div>
          )}
        </Card>

        <Card>
          <h2 className="mb-1 font-bold">알림</h2>
          {push && !(push.supported && push.permission === "granted") && (
            <div className="mb-3 flex items-center justify-between gap-3 rounded-2xl bg-cream px-4 py-3">
              {!push.supported ? (
                <p className="text-sm text-sub">
                  {isApp() ? "앱을 최신 버전으로 업데이트하면 알림을 받을 수 있어요" : "알림은 앱에서 받을 수 있어요"}
                </p>
              ) : push.permission === "denied" ? (
                <>
                  <p className="text-sm text-sub">휴대폰 설정에서 알림이 꺼져 있어요</p>
                  <Button variant="soft" className="h-9 shrink-0 px-4 text-sm" onClick={openNotificationSettings}>
                    설정 열기
                  </Button>
                </>
              ) : (
                <Button variant="soft" className="h-9 px-4 text-sm" loading={pushBusy} onClick={askPush}>
                  알림 받기
                </Button>
              )}
            </div>
          )}
          {settings.data ? (
            <div className="flex flex-col divide-y divide-line">
              <label className="flex items-center justify-between py-3">
                <span>상대가 기록하면 알림</span>
                <Toggle label="상대가 기록하면 알림" checked={settings.data.notifyPartnerPost} onChange={(v) => updateSetting({ notifyPartnerPost: v })} />
              </label>
              <label className="flex items-center justify-between py-3">
                <span>내 기록에 반응하면 알림</span>
                <Toggle label="내 기록에 반응하면 알림" checked={settings.data.notifyReaction} onChange={(v) => updateSetting({ notifyReaction: v })} />
              </label>
              <label className="flex items-center justify-between gap-3 py-3">
                <span className="min-w-0">
                  <span className="block">작년 오늘 알림</span>
                  <span className="block text-xs text-sub">매일 저녁 8시, 지난 오늘의 기록이 있을 때</span>
                </span>
                <Toggle label="작년 오늘 알림" checked={settings.data.notifyMemoryToday} onChange={(v) => updateSetting({ notifyMemoryToday: v })} />
              </label>
            </div>
          ) : (
            <Spinner />
          )}
        </Card>

        {LOCATION_SHARING_ENABLED && (
          <Card>
            <h2 className="mb-1 font-bold">위치</h2>
            <label className="flex items-center justify-between gap-3 py-3">
              <span className="min-w-0">
                <span className="block">위치 공유</span>
                <span className="block text-xs text-sub">
                  상대도 켜야 서로 위치를 볼 수 있어요{sharing.data?.partner ? " · 상대는 켜 둔 상태예요" : ""}
                </span>
              </span>
              <Toggle label="위치 공유" checked={sharing.data?.mine ?? false} onChange={onToggleSharing} />
            </label>
            <BackgroundLocationNotice sharing={sharing.data?.mine ?? false} />
            <Link href="/location/history" className="flex min-h-11 items-center justify-between py-2 text-[15px]">
              내 지난 경로
              <ChevronRight className="h-4 w-4 text-sub" />
            </Link>
            <button type="button" className="min-h-11 text-sm text-sub underline" onClick={() => setConfirm("locWithdraw")}>
              위치 동의 철회
            </button>
          </Card>
        )}

        <Card className="p-2">
          <MenuRow onClick={exportData} label="내 데이터 내보내기" desc="기록·사진·메모를 zip 파일로" right={busy && !confirm ? <Spinner /> : undefined} />
          <MenuRow onClick={logout} label="로그아웃" />
        </Card>

        <Card className="p-2">
          <MenuRow onClick={() => setConfirm("break")} label="커플 연결 해제" danger />
          <MenuRow onClick={() => setConfirm("withdraw")} label="회원 탈퇴" danger />
        </Card>

        <p className="pb-4 text-center text-xs text-sub">오늘의 우리 {isApp() ? "앱" : "웹"} · v1.0</p>
      </div>

      <PhotoSheet open={editPhoto} me={me} onClose={() => setEditPhoto(false)} onSaved={() => { setEditPhoto(false); refresh(); }} />
      <NicknameSheet open={editName} current={me.nickname} onClose={() => setEditName(false)} onSaved={() => { setEditName(false); refresh(); }} />
      <StartDateSheet
        open={editDate}
        current={couple.startedAt}
        onClose={() => setEditDate(false)}
        onSaved={() => {
          setEditDate(false);
          refresh();
          stats.mutate();
        }}
      />
      <LocationConsentSheet open={consentOpen} loading={consentBusy} initialBatch={sharing.data?.batchNotice ?? false} onClose={() => setConsentOpen(false)} onConfirm={(o) => void confirmConsent(o)} />
      <Confirm
        open={confirm === "locWithdraw"}
        title="위치 동의를 철회할까요?"
        desc="위치 공유가 꺼지고, 내 위치 기록(지난 경로·제공 기록)이 모두 삭제돼요. 되돌릴 수 없어요."
        confirmText="철회"
        danger
        loading={busy}
        onConfirm={() => void withdrawLocation()}
        onClose={() => !busy && setConfirm(null)}
      />
      <Confirm
        open={confirm === "break"}
        title="커플 연결을 해제할까요?"
        desc={
          <>
            두 사람 모두 커플이 없는 상태가 되고, <b>함께 쓴 기록은 더 이상 볼 수 없어요.</b> 필요하면 먼저 데이터를 내보내 주세요.
          </>
        }
        confirmText="해제"
        danger
        loading={busy}
        onConfirm={danger}
        onClose={() => setConfirm(null)}
      />
      <Confirm
        open={confirm === "withdraw"}
        title="정말 탈퇴할까요?"
        desc={
          <>
            커플 연결이 해제되고, 내가 쓴 기록·사진·반응·댓글·메모와 계정이 <b>모두 삭제돼요.</b> 되돌릴 수 없어요.
          </>
        }
        confirmText="탈퇴"
        danger
        loading={busy}
        onConfirm={danger}
        onClose={() => setConfirm(null)}
      />
    </>
  );
}

function StatRow({
  label,
  pick,
  unit,
  stats,
  highlight,
}: {
  label: string;
  pick: (s: MemberStats) => number;
  unit: string;
  stats: CoupleStats;
  highlight?: boolean;
}) {
  const cls = `w-16 text-center font-semibold ${highlight ? "text-brand-strong" : ""}`;
  return (
    <>
      <span className="text-sub">{label}</span>
      <span className={cls}>
        {pick(stats.me)}
        <span className="text-xs font-normal text-sub">{unit}</span>
      </span>
      <span className={cls}>
        {pick(stats.partner)}
        <span className="text-xs font-normal text-sub">{unit}</span>
      </span>
    </>
  );
}

function MenuRow({ label, desc, onClick, danger, right }: { label: string; desc?: string; onClick: () => void; danger?: boolean; right?: React.ReactNode }) {
  return (
    <Pressable press="dim" onClick={onClick} className="flex w-full items-center gap-3 rounded-2xl px-3 py-3.5 text-left hover:bg-black/5">
      <span className="min-w-0 flex-1">
        <span className={`block font-medium ${danger ? "text-[#d6404e]" : ""}`}>{label}</span>
        {desc && <span className="block text-xs text-sub">{desc}</span>}
      </span>
      {right ?? <ChevronRight className="h-4 w-4 text-sub" />}
    </Pressable>
  );
}

function PhotoSheet({ open, me, onClose, onSaved }: { open: boolean; me: User; onClose: () => void; onSaved: () => void }) {
  const toast = useToast();
  const [file, setFile] = useState<File | null>(null);
  const [busy, setBusy] = useState<"save" | "reset" | null>(null);
  const [wasOpen, setWasOpen] = useState(false);
  if (open !== wasOpen) {
    setWasOpen(open);
    if (open) setFile(null);
  }
  const run = async (kind: "save" | "reset", task: () => Promise<unknown>) => {
    setBusy(kind);
    try {
      await task();
      onSaved();
    } catch (err) {
      toast(errorMessage(err));
    } finally {
      setBusy(null);
    }
  };
  const save = () =>
    run("save", async () => {
      const profileImageKey = await uploadProfileImage(file!);
      await api("/users/me", { method: "PATCH", body: { nickname: me.nickname, profileImageKey } });
    });
  const reset = () => run("reset", () => api("/users/me/profile-image", { method: "DELETE" }));
  return (
    <Sheet open={open} onClose={onClose} title="프로필 사진">
      <div className="flex flex-col items-center gap-3 pb-2">
        <ProfilePhotoPicker name={me.nickname} seed={me.id} currentSrc={me.profileImageUrl} file={file} onChange={setFile} />
        <p className="text-sm text-sub">사진을 눌러 앨범에서 골라 주세요.</p>
      </div>
      <div className="mt-4 flex flex-col gap-2">
        <Button full loading={busy === "save"} disabled={!file || busy !== null} onClick={save}>
          저장
        </Button>
        {me.hasCustomProfileImage && !file && (
          <Button variant="soft" full loading={busy === "reset"} disabled={busy !== null} onClick={reset}>
            올린 사진 지우기
          </Button>
        )}
      </div>
    </Sheet>
  );
}

function NicknameSheet({ open, current, onClose, onSaved }: { open: boolean; current: string; onClose: () => void; onSaved: () => void }) {
  const toast = useToast();
  const [value, setValue] = useState(current);
  const [saving, setSaving] = useState(false);
  const [wasOpen, setWasOpen] = useState(false);
  if (open !== wasOpen) {
    setWasOpen(open);
    if (open) setValue(current);
  }
  const save = async (e: React.FormEvent) => {
    e.preventDefault();
    setSaving(true);
    try {
      await api("/users/me", { method: "PATCH", body: { nickname: value.trim() } });
      onSaved();
    } catch (err) {
      toast(errorMessage(err));
    } finally {
      setSaving(false);
    }
  };
  return (
    <Sheet open={open} onClose={onClose} title="닉네임 변경">
      <form onSubmit={save} className="flex flex-col gap-4">
        <Field label="닉네임" hint={`${value.length}/20`}>
          <input className={inputClass} value={value} onChange={(e) => setValue(e.target.value.slice(0, 20))} autoFocus />
        </Field>
        <Button type="submit" full loading={saving} disabled={!value.trim() || value.trim() === current}>
          저장
        </Button>
      </form>
    </Sheet>
  );
}

function StartDateSheet({ open, current, onClose, onSaved }: { open: boolean; current: string; onClose: () => void; onSaved: () => void }) {
  const toast = useToast();
  const [value, setValue] = useState(current);
  const [saving, setSaving] = useState(false);
  const [wasOpen, setWasOpen] = useState(false);
  if (open !== wasOpen) {
    setWasOpen(open);
    if (open) setValue(current);
  }
  const save = async (e: React.FormEvent) => {
    e.preventDefault();
    setSaving(true);
    try {
      await api("/couples/me", { method: "PATCH", body: { startedAt: value } });
      onSaved();
    } catch (err) {
      toast(errorMessage(err));
    } finally {
      setSaving(false);
    }
  };
  return (
    <Sheet open={open} onClose={onClose} title="사귄 날짜">
      <form onSubmit={save} className="flex flex-col gap-4">
        <Field label="처음 만난 날">
          <DateField label="처음 만난 날" value={value} max={todayKst()} onChange={setValue} />
        </Field>
        <Button type="submit" full loading={saving} disabled={value === current}>
          저장
        </Button>
      </form>
    </Sheet>
  );
}
