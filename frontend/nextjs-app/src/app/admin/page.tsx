"use client";

import { useCallback, useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { useAuth } from "@/context/AuthContext";
import { api, ApiError } from "@/lib/api";
import type { Category, Role, TechnicianWorkload, UserSummary } from "@/lib/types";

export default function AdminPage() {
  const { user, accessToken, loading } = useAuth();
  const router = useRouter();

  const [users, setUsers] = useState<UserSummary[]>([]);
  const [categories, setCategories] = useState<Category[]>([]);
  const [workloads, setWorkloads] = useState<TechnicianWorkload[]>([]);

  const [newEmail, setNewEmail] = useState("");
  const [newFullName, setNewFullName] = useState("");
  const [newPassword, setNewPassword] = useState("");
  const [newRole, setNewRole] = useState<Role>("TECHNICIAN");

  const [catCode, setCatCode] = useState("");
  const [catName, setCatName] = useState("");
  const [error, setError] = useState("");

  useEffect(() => {
    if (!loading && (!user || user.role !== "ADMIN")) {
      router.replace("/dashboard");
    }
  }, [loading, user, router]);

  const loadAdminData = useCallback(async () => {
    if (!accessToken || user?.role !== "ADMIN") return;
    try {
      const [u, c, w] = await Promise.all([
        api.listUsers(accessToken),
        api.listCategories(accessToken, false),
        api.getWorkloads(accessToken),
      ]);
      setUsers(u);
      setCategories(c);
      setWorkloads(w);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Erreur de chargement admin.");
    }
  }, [accessToken, user]);

  useEffect(() => {
    loadAdminData();
  }, [loadAdminData]);

  const handleCreateUser = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!accessToken) return;
    setError("");
    try {
      await api.createUser(accessToken, {
        email: newEmail,
        fullName: newFullName,
        password: newPassword,
        role: newRole,
      });
      setNewEmail("");
      setNewFullName("");
      setNewPassword("");
      await loadAdminData();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Impossible de créer l'utilisateur.");
    }
  };

  const handleCreateCategory = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!accessToken) return;
    setError("");
    try {
      await api.createCategory(accessToken, {
        code: catCode.toUpperCase(),
        name: catName,
        active: true,
      });
      setCatCode("");
      setCatName("");
      await loadAdminData();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Impossible de créer la catégorie.");
    }
  };

  if (loading || !user || user.role !== "ADMIN") {
    return <p className="py-12 text-center text-slate-500">Chargement...</p>;
  }

  return (
    <div className="space-y-8">
      <h1 className="text-2xl font-bold text-slate-900">Administration de la plateforme</h1>

      {error && (
        <p className="rounded-md bg-rose-50 px-4 py-3 text-sm text-rose-700">{error}</p>
      )}

      <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
        <section className="rounded-xl border border-slate-200 bg-white p-5">
          <h2 className="text-lg font-semibold">Créer un utilisateur / technicien</h2>
          <form onSubmit={handleCreateUser} className="mt-4 space-y-3">
            <input
              type="text"
              value={newFullName}
              onChange={(e) => setNewFullName(e.target.value)}
              placeholder="Nom complet"
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
            <input
              type="email"
              value={newEmail}
              onChange={(e) => setNewEmail(e.target.value)}
              placeholder="Email"
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
            <input
              type="password"
              value={newPassword}
              onChange={(e) => setNewPassword(e.target.value)}
              placeholder="Mot de passe (8+ caractères)"
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
            <select
              value={newRole}
              onChange={(e) => setNewRole(e.target.value as Role)}
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            >
              <option value="EMPLOYEE">EMPLOYEE</option>
              <option value="TECHNICIAN">TECHNICIAN</option>
              <option value="ADMIN">ADMIN</option>
            </select>
            <button
              type="submit"
              className="rounded-md bg-blue-600 px-4 py-2 text-sm font-semibold text-white hover:bg-blue-700"
            >
              Créer le compte
            </button>
          </form>
        </section>

        <section className="rounded-xl border border-slate-200 bg-white p-5">
          <h2 className="text-lg font-semibold">Ajouter une catégorie</h2>
          <form onSubmit={handleCreateCategory} className="mt-4 space-y-3">
            <input
              type="text"
              value={catCode}
              onChange={(e) => setCatCode(e.target.value)}
              placeholder="Code (ex: CLOUD_INFRA)"
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
            <input
              type="text"
              value={catName}
              onChange={(e) => setCatName(e.target.value)}
              placeholder="Nom affiché"
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
            <button
              type="submit"
              className="rounded-md bg-blue-600 px-4 py-2 text-sm font-semibold text-white hover:bg-blue-700"
            >
              Ajouter la catégorie
            </button>
          </form>

          <div className="mt-4 flex flex-wrap gap-2">
            {categories.map((c) => (
              <span key={c.id} className="rounded-full bg-slate-100 px-3 py-1 text-xs font-medium">
                {c.code}
              </span>
            ))}
          </div>
        </section>
      </div>

      <section className="rounded-xl border border-slate-200 bg-white p-5">
        <h2 className="text-lg font-semibold">Charge des techniciens ({workloads.length})</h2>
        <div className="mt-3 grid grid-cols-1 gap-3 md:grid-cols-3">
          {workloads.map((w) => (
            <div key={w.technicianId} className="rounded-lg border border-slate-200 p-3 text-sm">
              <p className="font-semibold">{w.fullName}</p>
              <p className="text-xs text-slate-500">{w.email}</p>
              <p className="mt-2">
                Charge : <strong>{w.activeTickets}</strong> / {w.maxConcurrentTickets} ·{" "}
                <span className={w.eligibleForAssignment ? "text-emerald-600" : "text-rose-600"}>
                  {w.eligibleForAssignment ? "Éligible" : "Indisponible"}
                </span>
              </p>
            </div>
          ))}
        </div>
      </section>

      <section className="rounded-xl border border-slate-200 bg-white p-5">
        <h2 className="text-lg font-semibold">Utilisateurs ({users.length})</h2>
        <ul className="mt-3 divide-y divide-slate-100 text-sm">
          {users.map((u) => (
            <li key={u.id} className="flex justify-between py-2">
              <span>
                {u.fullName} <span className="text-slate-400">({u.email})</span>
              </span>
              <span className="font-mono text-xs font-semibold text-slate-600">{u.role}</span>
            </li>
          ))}
        </ul>
      </section>
    </div>
  );
}
