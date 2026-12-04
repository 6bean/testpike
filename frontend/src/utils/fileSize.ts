/**
 * Shared byte-size formatter for file echo surfaces (picked-file lines,
 * upload slots, attachment tables). Second consumers must import this
 * instead of re-inlining a KB/MB ladder.
 */
export function formatFileSize(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes < 0) return '0 B'
  const units = ['B', 'KB', 'MB', 'GB', 'TB']
  let value = bytes
  let unit = 0
  while (value >= 1024 && unit < units.length - 1) {
    value /= 1024
    unit += 1
  }
  const text = unit === 0 || value >= 10 ? value.toFixed(0) : value.toFixed(1)
  return `${text} ${units[unit]}`
}
