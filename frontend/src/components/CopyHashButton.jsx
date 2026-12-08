import { useState } from 'react'
import { Check, Copy } from 'lucide-react'

export default function CopyHashButton({ value, label = 'Copy hash' }) {
  const [copied, setCopied] = useState(false)

  const handleCopy = async () => {
    if (!value || value === '—') return
    try {
      await navigator.clipboard.writeText(value)
      setCopied(true)
      setTimeout(() => setCopied(false), 1600)
    } catch {
      // Clipboard unavailable
    }
  }

  return (
    <button
      type="button"
      onClick={handleCopy}
      title={label}
      aria-label={label}
      className="clay-button inline-flex items-center justify-center h-6 w-6 rounded-lg text-[#132a2c]"
    >
      {copied ? (
        <Check className="h-3 w-3 text-[#1D6B52] stroke-[2.2]" />
      ) : (
        <Copy className="h-3 w-3 stroke-[1.75]" />
      )}
    </button>
  )
}
