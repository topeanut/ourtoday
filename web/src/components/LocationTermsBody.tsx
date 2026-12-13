import { LOCATION_TERMS } from "@/lib/locationTerms";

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

/** 약관 본문 (제목 제외). 페이지와 동의 시트에서 같이 씀 */
export function LocationTermsBody({ compact }: { compact?: boolean }) {
  const blocks = parse(LOCATION_TERMS);
  return (
    <div className={compact ? "text-[13px] leading-relaxed" : "text-[15px] leading-relaxed"}>
      {blocks.map((b) =>
        b.kind === "h" ? (
          <h2 key={b.key} className={`mb-2 font-bold ${compact ? "mt-4 text-sm" : "mt-7 text-base"}`}>
            {b.text}
          </h2>
        ) : (
          <p key={b.key} className={`mt-1.5 text-sub ${b.kind === "li" ? (b.depth ? "pl-8" : "pl-3") : ""}`}>
            <Inline text={b.text} />
          </p>
        ),
      )}
    </div>
  );
}
