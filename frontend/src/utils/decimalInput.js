const decimalPattern = /^-?(?:\d+\.?\d*|\.\d+)(?:e[+-]?\d+)?$/i

export function parseDecimalInput(value) {
  if (!decimalPattern.test(value)) return null
  const number = Number(value)
  return Number.isFinite(number) ? number : null
}
