"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useAuth } from "@/context/AuthContext";

export function Navbar() {
  const { user, logout } = useAuth();
  const router = useRouter();

  const handleLogout = async () => {
    await logout();
    router.push("/");
  };

  return (
    <header className="border-b border-slate-200 bg-white">
      <div className="mx-auto flex max-w-6xl items-center justify-between px-4 py-3">
        <div className="flex items-center gap-6">
          <Link href={user ? "/dashboard" : "/"} className="text-lg font-bold text-slate-900">
            HelpDesk <span className="text-blue-600">AI</span>
          </Link>
          {user && (
            <nav className="flex items-center gap-4 text-sm font-medium text-slate-600">
              <Link href="/dashboard" className="hover:text-blue-600">
                Tableau de bord
              </Link>
              {user.role !== "TECHNICIAN" && (
                <Link href="/tickets/new" className="hover:text-blue-600">
                  Nouveau ticket
                </Link>
              )}
              {user.role === "ADMIN" && (
                <Link href="/admin" className="hover:text-blue-600">
                  Administration
                </Link>
              )}
            </nav>
          )}
        </div>

        {user && (
          <div className="flex items-center gap-3 text-sm">
            <span className="rounded-full bg-slate-100 px-3 py-1 font-medium text-slate-700">
              {user.fullName} · {user.role}
            </span>
            <button
              id="logout-button"
              onClick={handleLogout}
              className="rounded border border-slate-300 px-3 py-1 text-slate-700 hover:bg-slate-100"
            >
              Déconnexion
            </button>
          </div>
        )}
      </div>
    </header>
  );
}
