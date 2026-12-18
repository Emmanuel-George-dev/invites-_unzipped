import { QueryClient } from "@tanstack/react-query";

/** One cache for the whole app: accounts, history and settings all live in the native store. */
export const queryClient = new QueryClient({
  defaultOptions: {
    queries: { retry: 1, refetchOnWindowFocus: false, staleTime: 2000 },
  },
});
