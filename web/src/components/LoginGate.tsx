"use client";

import { useEffect, useState } from "react";
import { usePathname, useRouter } from "next/navigation";
import { getToken, rememberReturnTo } from "@/lib/auth";
import { PageSpinner } from "./ui";

/** 로그인만 확인하는 가드 (커플 연결은 요구하지 않음) */
export function LoginGate({ children }: { children: React.ReactNode }) {
  const router = useRouter();
  const pathname = usePathname();
  const [ok, setOk] = useState(false);

  useEffect(() => {
    if (getToken()) {
      setOk(true);
      return;
    }
    rememberReturnTo(pathname);
    router.replace("/login");
  }, [pathname, router]);

  return ok ? <>{children}</> : <PageSpinner />;
}
