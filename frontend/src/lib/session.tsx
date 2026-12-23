import { useQueryClient } from "@tanstack/react-query";
import { createContext, type ReactNode, useContext, useEffect, useMemo, useState } from "react";
import { logout, onSessionChange, readSession, storeSession } from "./api";
import type { Permission, Session, User } from "./types";

interface SessionValue {
  user: User | null;
  can: (permission: Permission) => boolean;
  signIn: (session: Session) => void;
  signOut: () => Promise<void>;
}

const SessionContext = createContext<SessionValue | null>(null);

export function SessionProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<User | null>(() => readSession()?.user ?? null);
  const queryClient = useQueryClient();

  useEffect(
    () =>
      onSessionChange((session) => {
        setUser(session?.user ?? null);
        // Prevents the next user on this tab from seeing cached data of the previous one.
        if (!session) queryClient.clear();
      }),
    [queryClient],
  );

  const value = useMemo<SessionValue>(
    () => ({
      user,
      can: (permission) => user?.permissions.includes(permission) ?? false,
      signIn: storeSession,
      signOut: logout,
    }),
    [user],
  );
  return <SessionContext value={value}>{children}</SessionContext>;
}

export function useSession() {
  const session = useContext(SessionContext);
  if (!session) throw new Error("useSession must be used inside SessionProvider");
  return session;
}
