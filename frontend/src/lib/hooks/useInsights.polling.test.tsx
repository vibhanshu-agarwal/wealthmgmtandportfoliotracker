import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, renderHook } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { useMarketSummary } from "./useInsights";

const mockFetchMarketSummary = vi.fn().mockResolvedValue({});
vi.mock("@/lib/api/insights", () => ({
  fetchMarketSummary: () => mockFetchMarketSummary(),
  fetchTickerSummary: vi.fn(),
}));
vi.mock("@/lib/hooks/useAuthenticatedUserId", () => ({
  useAuthenticatedUserId: () => ({ userId: "u1", token: "t", status: "authenticated", error: null }),
}));

describe("useMarketSummary polling", () => {
  afterEach(() => vi.useRealTimers());

  it("re-reads the market summary every 15 minutes, not more often", async () => {
    vi.useFakeTimers();
    const client = new QueryClient();
    const wrapper = ({ children }: { children: ReactNode }) => (
      <QueryClientProvider client={client}>{children}</QueryClientProvider>
    );
    const { unmount } = renderHook(() => useMarketSummary(), { wrapper });
    await act(() => vi.advanceTimersByTimeAsync(0));
    expect(mockFetchMarketSummary).toHaveBeenCalledTimes(1);

    await act(() => vi.advanceTimersByTimeAsync(15 * 60_000 - 1));
    expect(mockFetchMarketSummary).toHaveBeenCalledTimes(1);

    await act(() => vi.advanceTimersByTimeAsync(1));
    expect(mockFetchMarketSummary).toHaveBeenCalledTimes(2);
    unmount();
  });
});
