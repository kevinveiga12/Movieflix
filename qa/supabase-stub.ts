/**
 * Stub do cliente Supabase para o harness visual.
 * Só devolve uma sessão falsa — o componente usa apenas o access_token.
 */
export const supabase = {
  auth: {
    getSession: async () => ({
      data: { session: { access_token: 'preview-token', user: { id: 'preview-user' } } },
      error: null,
    }),
    onAuthStateChange: () => ({ data: { subscription: { unsubscribe() {} } } }),
  },
  from: () => ({
    select: () => ({ eq: () => ({ order: async () => ({ data: [], error: null }) }) }),
  }),
}
