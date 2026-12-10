"use client";

import { useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { useAuth } from "@/context/AuthContext";
import { api, ApiError } from "@/lib/api";
import type { Category, Priority } from "@/lib/types";
import { validateTicketInput } from "@/lib/validation.mjs";

export default function NewTicketPage() {
  const { user, accessToken, loading } = useAuth();
  const router = useRouter();

  const [categories, setCategories] = useState<Category[]>([]);
  const [title, setTitle] = useState("");
  const [description, setDescription] = useState("");
  const [categoryCode, setCategoryCode] = useState("OTHER");
  const [priority, setPriority] = useState<Priority>("MEDIUM");
  const [error, setError] = useState("");
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    if (!loading && !user) {
      router.replace("/");
    }
  }, [loading, user, router]);

  useEffect(() => {
    if (!accessToken) return;
    api
      .listCategories(accessToken, true)
      .then((list) => {
        setCategories(list);
        if (list.length > 0) setCategoryCode(list[0].code);
      })
      .catch(() => {
        // Keep default fallback
      });
  }, [accessToken]);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError("");

    const check = validateTicketInput({ title, description });
    if (!check.valid) {
      setError(Object.values(check.errors)[0]);
      return;
    }

    if (!accessToken) return;
    setSubmitting(true);
    try {
      const created = await api.createTicket(accessToken, {
        title,
        description,
        categoryCode,
        priority,
      });
      router.push(`/tickets/${created.id}`);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Erreur lors de la création.");
    } finally {
      setSubmitting(false);
    }
  };

  if (loading || !user) {
    return <p className="py-12 text-center text-slate-500">Chargement...</p>;
  }

  return (
    <div className="mx-auto max-w-2xl rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
      <h1 className="text-xl font-bold text-slate-900">Signaler un incident IT</h1>
      <p className="mt-1 text-sm text-slate-500">
        Décrivez votre problème pour déclencher le suivi et la classification.
      </p>

      <form onSubmit={handleSubmit} className="mt-5 space-y-4">
        <div>
          <label htmlFor="ticket-title" className="block text-sm font-medium text-slate-700">
            Titre
          </label>
          <input
            id="ticket-title"
            type="text"
            value={title}
            onChange={(e) => setTitle(e.target.value)}
            placeholder="Ex : Coupure VPN sur le poste de travail"
            className="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
          />
        </div>

        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <div>
            <label htmlFor="ticket-category" className="block text-sm font-medium text-slate-700">
              Catégorie
            </label>
            <select
              id="ticket-category"
              value={categoryCode}
              onChange={(e) => setCategoryCode(e.target.value)}
              className="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            >
              {categories.length === 0 ? (
                <option value="OTHER">OTHER</option>
              ) : (
                categories.map((c) => (
                  <option key={c.id} value={c.code}>
                    {c.code} — {c.name}
                  </option>
                ))
              )}
            </select>
          </div>

          <div>
            <label htmlFor="ticket-priority" className="block text-sm font-medium text-slate-700">
              Priorité
            </label>
            <select
              id="ticket-priority"
              value={priority}
              onChange={(e) => setPriority(e.target.value as Priority)}
              className="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            >
              <option value="LOW">LOW</option>
              <option value="MEDIUM">MEDIUM</option>
              <option value="HIGH">HIGH</option>
              <option value="CRITICAL">CRITICAL</option>
            </select>
          </div>
        </div>

        <div>
          <label htmlFor="ticket-description" className="block text-sm font-medium text-slate-700">
            Description détaillée
          </label>
          <textarea
            id="ticket-description"
            rows={5}
            value={description}
            onChange={(e) => setDescription(e.target.value)}
            placeholder="Décrivez les symptômes, messages d'erreur et étapes pour reproduire..."
            className="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
          />
        </div>

        {error && (
          <p id="ticket-error" className="rounded bg-rose-50 px-3 py-2 text-sm text-rose-700">
            {error}
          </p>
        )}

        <div className="flex justify-end gap-3">
          <button
            type="button"
            onClick={() => router.back()}
            className="rounded-md border border-slate-300 px-4 py-2 text-sm text-slate-700 hover:bg-slate-50"
          >
            Annuler
          </button>
          <button
            id="create-ticket-submit"
            type="submit"
            disabled={submitting}
            className="rounded-md bg-blue-600 px-4 py-2 text-sm font-semibold text-white hover:bg-blue-700 disabled:opacity-50"
          >
            {submitting ? "Envoi..." : "Créer le ticket"}
          </button>
        </div>
      </form>
    </div>
  );
}
