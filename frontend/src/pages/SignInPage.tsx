import { useMutation } from "@tanstack/react-query";
import { type FormEvent, useState } from "react";
import { Button, ErrorMessage, Field, Input } from "../components/ui";
import { ApiError, login, register } from "../lib/api";
import { useSession } from "../lib/session";

export function SignInPage() {
  const { signIn } = useSession();
  const [registering, setRegistering] = useState(false);
  const [form, setForm] = useState({ email: "", password: "", fullName: "" });
  const submit = useMutation({
    mutationFn: async () => {
      if (registering) await register(form.email, form.password, form.fullName);
      return login(form.email, form.password);
    },
    onSuccess: signIn,
  });
  const fieldErrors = submit.error instanceof ApiError ? submit.error.fieldErrors : {};
  const update = (name: keyof typeof form) => (event: { target: { value: string } }) => setForm({ ...form, [name]: event.target.value });
  const handleSubmit = (event: FormEvent) => {
    event.preventDefault();
    submit.mutate();
  };

  return (
    <main className="grid min-h-dvh place-items-center p-4">
      <div className="w-full max-w-sm rounded-lg border border-line bg-surface p-6">
        <div className="mb-5 flex items-center gap-2"><img src="/favicon.svg" alt="" className="size-8" />
          <div><h1 className="text-lg font-semibold">FulfillOps</h1><p className="text-muted">Order and inventory operations</p></div></div>
        <form onSubmit={handleSubmit} className="grid gap-3">
          {registering && <Field label="Full name" error={fieldErrors.fullName}><Input required autoComplete="name" value={form.fullName} onChange={update("fullName")} /></Field>}
          <Field label="Email" error={fieldErrors.email}><Input type="email" required autoComplete="username" value={form.email} onChange={update("email")} /></Field>
          <Field label="Password" error={fieldErrors.password} hint={registering ? "At least 10 characters" : undefined}>
            <Input type="password" required minLength={registering ? 10 : undefined} autoComplete={registering ? "new-password" : "current-password"} value={form.password} onChange={update("password")} />
          </Field>
          {submit.isError && <ErrorMessage error={submit.error} />}
          <Button type="submit" variant="primary" busy={submit.isPending}>{registering ? "Create account" : "Sign in"}</Button>
        </form>
        <Button variant="ghost" className="mt-2 w-full" onClick={() => { submit.reset(); setRegistering(!registering); }}>
          {registering ? "I already have an account" : "Create a customer account"}
        </Button>
      </div>
    </main>
  );
}
