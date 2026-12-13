import { notFound } from "next/navigation";
import type { Metadata } from "next";
import { LOCATION_SHARING_ENABLED } from "@/lib/features";
import { LOCATION_TERMS } from "@/lib/locationTerms";

export const metadata: Metadata = { title: "위치기반서비스 이용약관" };

type Block =
  | { kind: "h"; text: string; key: number }
  | { kind: "p"; text: string; key: number }
  | { kind: "li"; text: string; depth: number; key: number };

function parse(src: string): Block[] {
  const out: Block[] = [];
  src.split("\n").forEach((raw, key) => {
    if (!raw.trim()) return;
    if (raw.startsWith("## ")) return void out.push({ kind: "h", text: raw.slice(3), key });
    const m = /^(\s*)(?:\d+\.|-)\s+(.*)$/.exec(raw);
    if (m) return void out.push({ kind: "li", text: raw.trim(), depth: m[1].length >= 3 ? 1 : 0, key });
    out.push({ kind: "p", text: raw.trim(), key });
  });
  return out;
}

/** **굵게** 만 처리 */
function Inline({ text }: { text: string }) {
  return (
    <>
      {text.split(/(\*\*[^*]+\*\*)/).map((part, i) =>
        part.startsWith("**") ? <b key={i}>{part.slice(2, -2)}</b> : <span key={i}>{part}</span>,
      )}
    </>
  );
}

/** 위치기반서비스 이용약관 (공개, 로그인 없이 열람). 위치 공유 스위치가 꺼져 있으면 없는 페이지 */
export default function LocationTermsPage() {
  if (!LOCATION_SHARING_ENABLED) notFound();
  const blocks = parse(LOCATION_TERMS);
  return (
    <main className="mx-auto w-full max-w-2xl px-5 pb-16 pt-8 text-[15px] leading-relaxed">
      <h1 className="mb-6 text-xl font-bold">오늘의 우리 위치기반서비스 이용약관</h1>
      {blocks.map((b) =>
        b.kind === "h" ? (
          <h2 key={b.key} className="mb-2 mt-7 text-base font-bold">
            {b.text}
          </h2>
        ) : b.kind === "li" ? (
          <p key={b.key} className={`mt-1.5 text-sub ${b.depth ? "pl-8" : "pl-3"}`}>
            <Inline text={b.text} />
          </p>
        ) : (
          <p key={b.key} className="mt-1.5 text-sub">
            <Inline text={b.text} />
          </p>
        ),
      )}
    </main>
  );
}
