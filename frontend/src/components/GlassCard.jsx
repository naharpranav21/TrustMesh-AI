export default function GlassCard({
  title,
  subtitle,
  action,
  className = '',
  children,
}) {
  const hasHeader = Boolean(title || subtitle || action)

  return (
    <section className={`clay-surface rounded-2xl p-6 ${className}`.trim()}>
      {hasHeader && (
        <header className="flex items-start justify-between gap-4 pb-4 mb-4 border-b border-[#132a2c]/12">
          <div className="min-w-0">
            {title && (
              <h5 className="font-heading font-bold tracking-tight text-[#132a2c]">
                {title}
              </h5>
            )}
            {subtitle && (
              <p className="mt-1 text-sm text-[#24484b]">{subtitle}</p>
            )}
          </div>
          {action && <div className="shrink-0">{action}</div>}
        </header>
      )}
      {children}
    </section>
  )
}
