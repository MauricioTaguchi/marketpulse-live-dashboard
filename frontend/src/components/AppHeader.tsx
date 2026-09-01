import { memo, useCallback, useEffect, useRef, useState } from "react";
import { ChevronDownIcon, MenuIcon, MoonIcon, PulseLogo, SunIcon } from "./icons";
import { MARKET_SYMBOLS, type ConnectionState, type MarketSymbol, type Theme, type ViewId } from "../types/market";
import { symbolLabel } from "../lib/format";

const CONNECTION_COPY: Record<ConnectionState, string> = {
  LIVE: "Live",
  DEMO: "Demo mode",
  CONNECTING: "Connecting",
  RECONNECTING: "Reconnecting",
  STALE: "Stale data",
  OFFLINE: "Offline",
};

interface HeaderProps {
  view: ViewId;
  symbol: MarketSymbol;
  connection: ConnectionState;
  theme: Theme;
  onViewChange: (view: ViewId) => void;
  onSymbolChange: (symbol: MarketSymbol) => void;
  onThemeToggle: () => void;
}

const Navigation = memo(function Navigation({ view, onViewChange, mobile = false }: Pick<HeaderProps, "view" | "onViewChange"> & { mobile?: boolean }) {
  return (
    <nav className={mobile ? "app-nav app-nav--mobile" : "app-nav"} aria-label="Primary navigation">
      <button className={view === "overview" ? "app-nav__item is-active" : "app-nav__item"} onClick={() => onViewChange("overview")} aria-current={view === "overview" ? "page" : undefined}>Overview</button>
      <button className={view === "pipeline" ? "app-nav__item is-active" : "app-nav__item"} onClick={() => onViewChange("pipeline")} aria-current={view === "pipeline" ? "page" : undefined}>Pipeline</button>
    </nav>
  );
});

export const AppHeader = memo(function AppHeader({ view, symbol, connection, theme, onViewChange, onSymbolChange, onThemeToggle }: HeaderProps) {
  const [menuOpen, setMenuOpen] = useState(false);
  const menuTriggerRef = useRef<HTMLButtonElement>(null);
  const handleSymbol = useCallback((event: React.ChangeEvent<HTMLSelectElement>) => {
    onSymbolChange(event.target.value as MarketSymbol);
  }, [onSymbolChange]);
  const closeMenu = useCallback(() => {
    setMenuOpen(false);
    window.requestAnimationFrame(() => menuTriggerRef.current?.focus());
  }, []);

  useEffect(() => {
    if (!menuOpen) return undefined;
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") closeMenu();
    };
    window.addEventListener("keydown", handleKeyDown);
    return () => window.removeEventListener("keydown", handleKeyDown);
  }, [closeMenu, menuOpen]);

  return (
    <header className="app-header">
      <div className="app-header__row">
        <a className="brand" href="#main-content" aria-label="MarketPulse, go to content">
          <PulseLogo className="brand__icon" />
          <span>MarketPulse</span>
        </a>
        <Navigation view={view} onViewChange={onViewChange} />
        <div className="app-header__controls">
          <label className="symbol-select">
            <span className="sr-only">Market pair</span>
            <select value={symbol} onChange={handleSymbol} aria-label="Select market pair">
              {MARKET_SYMBOLS.map((item) => <option key={item} value={item}>{symbolLabel(item)}</option>)}
            </select>
            <ChevronDownIcon className="symbol-select__icon" />
          </label>
          <div className={`connection connection--${connection.toLowerCase()}`} role="status" aria-live="polite">
            <span className="connection__dot" />
            <span>{CONNECTION_COPY[connection]}</span>
          </div>
          <button className="icon-button theme-button" type="button" onClick={onThemeToggle} aria-label={theme === "dark" ? "Switch to light theme" : "Switch to dark theme"}>
            {theme === "dark" ? <SunIcon /> : <MoonIcon />}
          </button>
          <div className="mobile-menu">
            <button ref={menuTriggerRef} className="icon-button mobile-menu__trigger" type="button" onClick={() => setMenuOpen((open) => !open)} aria-expanded={menuOpen} aria-controls="mobile-utility-menu" aria-label={menuOpen ? "Close options" : "Open options"}>
              <MenuIcon />
            </button>
            {menuOpen ? (
              <div className="mobile-menu__popover" id="mobile-utility-menu">
                <button type="button" onClick={() => { onThemeToggle(); closeMenu(); }}>
                  {theme === "dark" ? <SunIcon /> : <MoonIcon />}
                  {theme === "dark" ? "Light theme" : "Dark theme"}
                </button>
              </div>
            ) : null}
          </div>
        </div>
      </div>
      <Navigation view={view} onViewChange={onViewChange} mobile />
    </header>
  );
});
