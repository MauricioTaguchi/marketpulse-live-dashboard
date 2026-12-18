import "@testing-library/jest-dom/vitest";
import { cleanup } from "@testing-library/react";
import React from "react";
import { afterEach, vi } from "vitest";

afterEach(() => cleanup());

Object.defineProperty(window, "matchMedia", {
  writable: true,
  value: vi.fn().mockImplementation((query: string) => ({
    matches: false,
    media: query,
    onchange: null,
    addListener: vi.fn(),
    removeListener: vi.fn(),
    addEventListener: vi.fn(),
    removeEventListener: vi.fn(),
    dispatchEvent: vi.fn(),
  })),
});

class ResizeObserverMock {
  observe() {}
  unobserve() {}
  disconnect() {}
}

vi.stubGlobal("ResizeObserver", ResizeObserverMock);

// Chart registration belongs to the browser renderer, which is stubbed in jsdom.
vi.mock("apexcharts/candlestick", () => ({}));
vi.mock("apexcharts/bar", () => ({}));
vi.mock("apexcharts/line", () => ({}));
vi.mock("apexcharts/features/annotations", () => ({}));
vi.mock("apexcharts/features/legend", () => ({}));
vi.mock("apexcharts/features/keyboard", () => ({}));
vi.mock("react-apexcharts/core", () => ({
  default: ({ type }: { type: string }) =>
    React.createElement("div", { "data-testid": `apex-${type}`, role: "presentation" }),
}));
