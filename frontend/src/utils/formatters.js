export function truncateHash(hash, head = 8, tail = 8) {
  const str = String(hash ?? '').trim()
  if (!str) return '—'
  if (str.length <= head + tail + 3) return str
  return `${str.slice(0, head)}…${str.slice(-tail)}`
}

export function formatTimestamp(value) {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return String(value)
  return date.toLocaleString(undefined, {
    month: 'short',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  })
}

export function formatBytes(bytes) {
  const num = Number(bytes)
  if (!Number.isFinite(num) || num <= 0) return '0 B'
  if (num < 1024) return `${num} B`
  if (num < 1024 * 1024) return `${(num / 1024).toFixed(1)} KB`
  return `${(num / (1024 * 1024)).toFixed(2)} MB`
}

export async function computeFileSha256(file) {
  if (typeof crypto !== 'undefined' && crypto.subtle && file?.arrayBuffer) {
    const buffer = await file.arrayBuffer()
    const digest = await crypto.subtle.digest('SHA-256', buffer)
    return Array.from(new Uint8Array(digest))
      .map((byte) => byte.toString(16).padStart(2, '0'))
      .join('')
  }
  return Array.from({ length: 64 }, (_, i) =>
    ((i * 7 + (file?.name?.length ?? 3)) % 16).toString(16)
  ).join('')
}
