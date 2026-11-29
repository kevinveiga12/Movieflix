/**
 * Stub de AuthContext para o harness visual.
 *
 * O componente real só usa `user?.id`; aqui devolvemos um usuário fixo para
 * que a página carregue os canais sem depender de sessão Supabase.
 */
import type { ReactNode } from 'react'

export function AuthProvider({ children }: { children: ReactNode }) {
  return <>{children}</>
}

export function useAuth() {
  return {
    user: { id: 'preview-user', email: 'preview@movieflix.local' },
    session: null,
    profile: null,
    loading: false,
    signOut: async () => {},
    refreshProfile: async () => {},
  } as never
}
