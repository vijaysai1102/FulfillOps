import { useMutation } from "@tanstack/react-query";
import { useState } from "react";
import { Button, ErrorMessage, Field, Input, PageHeader, Panel } from "../components/ui";
import { ApiError, api, readSession, storeSession } from "../lib/api";
import { useSession } from "../lib/session";
import type { User } from "../lib/types";

export default function ProfilePage() {
  const { user, signOut } = useSession();
  const [fullName, setFullName] = useState(user?.fullName ?? "");
  const [passwords, setPasswords] = useState({ currentPassword: "", newPassword: "" });
  const rename = useMutation({
    mutationFn: () => api<User>("/users/me", { method: "PUT", body: { fullName } }),
    onSuccess: (updated) => { const session = readSession(); if (session) storeSession({ ...session, user: updated }); },
  });
  // The server ends all sessions after a password change, so the user has to sign in again.
  const changePassword = useMutation({ mutationFn: () => api("/users/me/password", { method: "PUT", body: passwords }), onSuccess: signOut });
  const errors = changePassword.error instanceof ApiError ? changePassword.error.fieldErrors : {};
  return (
    <>
      <PageHeader title="Your profile" description={user?.email} />
      <div className="grid items-start gap-4 lg:grid-cols-2">
        <Panel title="Details"><form className="grid gap-3 p-4" onSubmit={(event) => { event.preventDefault(); rename.mutate(); }}>
          <Field label="Full name"><Input required maxLength={120} autoComplete="name" value={fullName} onChange={(event) => setFullName(event.target.value)} /></Field>
          {rename.isError && <ErrorMessage error={rename.error} />}
          <div className="flex items-center justify-end gap-3"><span role="status" className="text-good">{rename.isSuccess && "Saved"}</span><Button type="submit" variant="primary" busy={rename.isPending}>Save name</Button></div></form></Panel>
        <Panel title="Password"><form className="grid gap-3 p-4" onSubmit={(event) => { event.preventDefault(); changePassword.mutate(); }}>
          <Field label="Current password"><Input type="password" required autoComplete="current-password" value={passwords.currentPassword} onChange={(event) => setPasswords({ ...passwords, currentPassword: event.target.value })} /></Field>
          <Field label="New password" error={errors.newPassword} hint="At least 10 characters. You will sign in again afterwards."><Input type="password" required minLength={10} maxLength={72} autoComplete="new-password" value={passwords.newPassword} onChange={(event) => setPasswords({ ...passwords, newPassword: event.target.value })} /></Field>
          {changePassword.isError && <ErrorMessage error={changePassword.error} />}
          <div className="flex justify-end"><Button type="submit" variant="primary" busy={changePassword.isPending}>Change password</Button></div></form></Panel>
      </div>
    </>
  );
}
