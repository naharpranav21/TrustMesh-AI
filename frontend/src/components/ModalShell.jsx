import { useEffect } from 'react'
import { X } from 'lucide-react'

export default function ModalShell({
  title,
  subtitle,
  maxWidthClass = 'max-w-lg',
  onClose,
  children,
}) {
  useEffect(() => {
    const handleKeyDown = (event) => {
      if (event.key === 'Escape') onClose()
    }
    window.addEventListener('keydown', handleKeyDown)
    return () => window.removeEventListener('keydown', handleKeyDown)
  }, [onClose])

  return (
    <div
      className="fixed inset-0 z-40 flex items-center justify-center bg-[#132a2c]/25 backdrop-blur-sm p-4"
      onClick={onClose}
    >
      <div
        role="dialog"
        aria-modal="true"
        aria-label={title}
        onClick={(event) => event.stopPropagation()}
        className={`w-full ${maxWidthClass} max-h-[90vh] overflow-y-auto rounded-2xl bg-[#e4eff0]/95 backdrop-blur-xl border border-white/60 shadow-[0_20px_48px_-10px_rgba(35,68,70,0.22),inset_0_2px_4px_rgba(255,255,255,0.6)] p-6 text-[#132a2c]`}
      >
        <div className="flex items-start justify-between gap-4 pb-4 mb-5 border-b border-[#132a2c]/12">
          <div>
            <h5 className="font-heading font-bold text-[#132a2c]">{title}</h5>
            {subtitle && (
              <p className="mt-1 text-sm text-[#24484b]">{subtitle}</p>
            )}
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close modal"
            className="clay-button inline-flex h-7 w-7 items-center justify-center rounded-2xl text-[#132a2c]"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        {children}
      </div>
    </div>
  )
}
