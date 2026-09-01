import { memo, type SVGProps } from "react";
import type { HealthState, PipelineStage } from "../types/market";

type IconProps = SVGProps<SVGSVGElement> & { title?: string };

function Svg({ title, children, ...props }: IconProps & { children: React.ReactNode }) {
  return (
    <svg aria-hidden={title ? undefined : true} role={title ? "img" : undefined} {...props}>
      {title ? <title>{title}</title> : null}
      {children}
    </svg>
  );
}

export const PulseLogo = memo(function PulseLogo(props: IconProps) {
  return (
    <Svg viewBox="0 0 42 30" fill="none" {...props}>
      <path
        d="M2 16h6l3.2-8 5.2 18L22 3l4.8 23 4.4-12 2.8 5h6"
        stroke="currentColor"
        strokeWidth="2.8"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </Svg>
  );
});

export const ChevronDownIcon = memo(function ChevronDownIcon(props: IconProps) {
  return (
    <Svg viewBox="0 0 24 24" fill="none" {...props}>
      <path d="m7 9.5 5 5 5-5" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" />
    </Svg>
  );
});

export const SunIcon = memo(function SunIcon(props: IconProps) {
  return (
    <Svg viewBox="0 0 24 24" fill="none" {...props}>
      <circle cx="12" cy="12" r="4" stroke="currentColor" strokeWidth="1.8" />
      <path d="M12 2v2M12 20v2M4.93 4.93l1.42 1.42M17.65 17.65l1.42 1.42M2 12h2M20 12h2M4.93 19.07l1.42-1.42M17.65 6.35l1.42-1.42" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" />
    </Svg>
  );
});

export const MoonIcon = memo(function MoonIcon(props: IconProps) {
  return (
    <Svg viewBox="0 0 24 24" fill="none" {...props}>
      <path d="M20 15.7A8.5 8.5 0 0 1 8.3 4a8.5 8.5 0 1 0 11.7 11.7Z" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" />
    </Svg>
  );
});

export const MenuIcon = memo(function MenuIcon(props: IconProps) {
  return (
    <Svg viewBox="0 0 24 24" fill="none" {...props}>
      <path d="M4 6h16M4 12h16M4 18h16" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" />
    </Svg>
  );
});

export const ExpandIcon = memo(function ExpandIcon(props: IconProps) {
  return (
    <Svg viewBox="0 0 24 24" fill="none" {...props}>
      <path d="M8 3H3v5M16 3h5v5M21 16v5h-5M3 16v5h5" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" />
    </Svg>
  );
});

export const StarIcon = memo(function StarIcon(props: IconProps) {
  return (
    <Svg viewBox="0 0 24 24" {...props}>
      <path d="m12 2.8 2.8 5.7 6.2.9-4.5 4.4 1.1 6.2-5.6-2.9L6.4 20l1.1-6.2L3 9.4l6.2-.9L12 2.8Z" fill="currentColor" />
    </Svg>
  );
});

export const ArrowRightIcon = memo(function ArrowRightIcon(props: IconProps) {
  return (
    <Svg viewBox="0 0 34 16" fill="none" {...props}>
      <path d="M1 8h30M26 3l5 5-5 5" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" />
    </Svg>
  );
});

export const HealthIcon = memo(function HealthIcon({ state, ...props }: IconProps & { state: HealthState }) {
  if (state === "HEALTHY") {
    return (
      <Svg viewBox="0 0 20 20" fill="none" {...props}>
        <circle cx="10" cy="10" r="8" fill="currentColor" />
        <path d="m6.3 10 2.2 2.2 5-5" stroke="var(--color-bg)" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" />
      </Svg>
    );
  }
  if (state === "DEGRADED") {
    return (
      <Svg viewBox="0 0 20 20" fill="none" {...props}>
        <path d="M10 2.2 18 17H2L10 2.2Z" fill="currentColor" />
        <path d="M10 7v4.5M10 14.2v.1" stroke="var(--color-bg)" strokeWidth="1.8" strokeLinecap="round" />
      </Svg>
    );
  }
  return (
    <Svg viewBox="0 0 20 20" fill="none" {...props}>
      <circle cx="10" cy="10" r="8" fill="currentColor" />
      <path d="m7 7 6 6M13 7l-6 6" stroke="var(--color-bg)" strokeWidth="1.8" strokeLinecap="round" />
    </Svg>
  );
});

export const StageIcon = memo(function StageIcon({ stage, ...props }: IconProps & { stage: PipelineStage["id"] }) {
  const common = { stroke: "currentColor", strokeWidth: 1.7, strokeLinecap: "round" as const, strokeLinejoin: "round" as const };
  if (stage === "source") {
    return <Svg viewBox="0 0 32 32" fill="none" {...props}><path d="M16 3 25 8 16 13 7 8l9-5ZM7 13l9 5 9-5M7 18l9 5 9-5M7 23l9 5 9-5" {...common} /></Svg>;
  }
  if (stage === "backend") {
    return <Svg viewBox="0 0 32 32" fill="none" {...props}><path d="M6 8.5h20v15H6zM10 13h12M10 18h7M9 5v3.5M23 5v3.5" {...common} /></Svg>;
  }
  if (stage === "cache") {
    return <Svg viewBox="0 0 32 32" fill="none" {...props}><ellipse cx="16" cy="8" rx="10" ry="4" {...common} /><path d="M6 8v7c0 2.2 4.5 4 10 4s10-1.8 10-4V8M6 15v7c0 2.2 4.5 4 10 4s10-1.8 10-4v-7" {...common} /></Svg>;
  }
  if (stage === "database") {
    return <Svg viewBox="0 0 32 32" fill="none" {...props}><ellipse cx="16" cy="7" rx="9" ry="3.5" {...common} /><path d="M7 7v17c0 2 4 3.5 9 3.5s9-1.5 9-3.5V7M7 15c0 2 4 3.5 9 3.5s9-1.5 9-3.5" {...common} /></Svg>;
  }
  if (stage === "socket") {
    return <Svg viewBox="0 0 32 32" fill="none" {...props}><path d="M5 11a13 13 0 0 1 22 0M9 15a8.5 8.5 0 0 1 14 0M13 19a4 4 0 0 1 6 0" {...common} /><circle cx="16" cy="24" r="2" fill="currentColor" /></Svg>;
  }
  return <Svg viewBox="0 0 32 32" fill="none" {...props}><circle cx="16" cy="16" r="12" {...common} /><circle cx="16" cy="16" r="4" {...common} /><path d="M16 4v8M16 20v8M4 16h8M20 16h8" {...common} /></Svg>;
});
