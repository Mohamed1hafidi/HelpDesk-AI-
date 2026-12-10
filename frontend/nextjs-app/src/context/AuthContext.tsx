"use client";

import React, { createContext, useCallback, useContext, useEffect, useState } from "react";
import { api } from "@/lib/api";
import type { AuthResponse, UserSummary } from "@/lib/types";

interface AuthContextValue {
  user: UserSummary | null;
  accessToken: string | null;
  loading: boolean;
  login: (email: string, password: string) => Promise<void>;
  register: (email: string, password: string, fullName: string) => Promise<void>;
  logout: () => Promise<void>;
  refreshUser: () => Promise<void>;
}

const AuthContext = createContext<AuthContextValue | undefined>(undefined);

const ACCESS_KEY = "helpdesk_access_token";
const REFRESH_KEY = "helpdesk_refresh_token";
const USER_KEY = "helpdesk_user";

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [user, setUser] = useState<UserSummary | null>(null);
  const [accessToken, setAccessToken] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);

  const persistSession = useCallback((auth: AuthResponse) => {
    setAccessToken(auth.accessToken);
    setUser(auth.user);
    localStorage.setItem(ACCESS_KEY, auth.accessToken);
    localStorage.setItem(REFRESH_KEY, auth.refreshToken);
    localStorage.setItem(USER_KEY, JSON.stringify(auth.user));
  }, []);

  const clearSession = useCallback(() => {
    setAccessToken(null);
    setUser(null);
    localStorage.removeItem(ACCESS_KEY);
    localStorage.removeItem(REFRESH_KEY);
    localStorage.removeItem(USER_KEY);
  }, []);

  useEffect(() => {
    const savedToken = localStorage.getItem(ACCESS_KEY);
    const savedRefresh = localStorage.getItem(REFRESH_KEY);
    const savedUser = localStorage.getItem(USER_KEY);

    if (!savedToken || !savedUser) {
      setLoading(false);
      return;
    }

    api
      .me(savedToken)
      .then((freshUser) => {
        setAccessToken(savedToken);
        setUser(freshUser);
        localStorage.setItem(USER_KEY, JSON.stringify(freshUser));
      })
      .catch(async () => {
        if (savedRefresh) {
          try {
            const refreshed = await api.refresh(savedRefresh);
            persistSession(refreshed);
            return;
          } catch {
            // Fall through to clear session
          }
        }
        clearSession();
      })
      .finally(() => setLoading(false));
  }, [clearSession, persistSession]);

  const login = async (email: string, password: string) => {
    const auth = await api.login(email, password);
    persistSession(auth);
  };

  const register = async (email: string, password: string, fullName: string) => {
    const auth = await api.register(email, password, fullName);
    persistSession(auth);
  };

  const logout = async () => {
    const refreshToken = localStorage.getItem(REFRESH_KEY);
    if (refreshToken) {
      try {
        await api.logout(refreshToken);
      } catch {
        // Ignore network errors on logout
      }
    }
    clearSession();
  };

  const refreshUser = async () => {
    if (!accessToken) return;
    const fresh = await api.me(accessToken);
    setUser(fresh);
    localStorage.setItem(USER_KEY, JSON.stringify(fresh));
  };

  return (
    <AuthContext.Provider
      value={{ user, accessToken, loading, login, register, logout, refreshUser }}
    >
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error("useAuth must be used inside AuthProvider");
  }
  return ctx;
}
