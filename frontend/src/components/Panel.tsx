import { memo, type HTMLAttributes, type ReactNode } from "react";

interface PanelProps extends HTMLAttributes<HTMLElement> {
  title?: string;
  action?: ReactNode;
  bodyClassName?: string;
}

export const Panel = memo(function Panel({
  title,
  action,
  bodyClassName = "",
  className = "",
  children,
  ...props
}: PanelProps) {
  return (
    <section className={`panel ${className}`} {...props}>
      {title || action ? (
        <div className="panel__header">
          {title ? <h2 className="panel__title">{title}</h2> : <span />}
          {action}
        </div>
      ) : null}
      <div className={`panel__body ${bodyClassName}`}>{children}</div>
    </section>
  );
});
