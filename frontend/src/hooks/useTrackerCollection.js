import { useCallback, useEffect, useState } from 'react'

export function formatCollectionError(error) {
  if (error instanceof TypeError) {
    return 'Cannot reach the server. Check your connection and try again.'
  }
  return error?.message || 'The request failed.'
}

export default function useTrackerCollection(load, prepare) {
  const [version, setVersion] = useState(0)
  const [result, setResult] = useState(null)
  const refresh = useCallback(() => setVersion(previous => previous + 1), [])

  useEffect(() => {
    const controller = new AbortController()
    const { signal } = controller

    async function read() {
      if (signal.aborted) return
      try {
        const records = await load({ signal })
        if (signal.aborted) return
        if (!Array.isArray(records)) throw new Error('The server returned an unexpected response.')
        setResult({ version, records: prepare ? prepare(records) : records, error: undefined })
      } catch (error) {
        if (!signal.aborted && error.name !== 'AbortError') {
          setResult(previous => ({
            version,
            records: previous?.records,
            error: formatCollectionError(error),
          }))
        }
      }
    }

    queueMicrotask(read)
    return () => controller.abort()
  }, [load, prepare, version])

  const hasRecords = Array.isArray(result?.records)
  const isCurrent = result?.version === version
  return {
    records: result?.records ?? [],
    error: isCurrent ? result.error : undefined,
    loading: !isCurrent && !hasRecords,
    refreshing: !isCurrent && hasRecords,
    refresh,
  }
}
