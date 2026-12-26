import { useEffect, useId, useLayoutEffect, useMemo, useRef, useState } from 'react'
import { getExerciseProgress } from '../services/api'
import { aggregateProgress, filterProgress, formatProgressDate, layoutProgress } from '../utils/exerciseProgress'
import './ExerciseProgressChart.css'

const ranges = [
  { label: '7 Days', days: 7 },
  { label: '30 Days', days: 30 },
  { label: '90 Days', days: 90 },
  { label: 'All Time', days: null },
]

export default function ExerciseProgressChart({ exercise, onClose }) {
  const headingId = useId()
  const [days, setDays] = useState(null)

  return (
    <section className="exercise-progress" aria-labelledby={headingId}>
      <header className="exercise-progress__header">
        <div>
          <h2 id={headingId}>{exercise.name} progress</h2>
          <p>Heaviest set per workout date</p>
        </div>
        <button type="button" onClick={onClose}>Close</button>
      </header>
      <div className="exercise-progress__ranges" role="group" aria-label="Progress time range">
        {ranges.map(range => (
          <button key={range.label} type="button" aria-pressed={range.days === days}
            onClick={() => setDays(range.days)}>
            {range.label}
          </button>
        ))}
      </div>
      <ProgressData key={exercise.id} exerciseId={exercise.id} days={days} />
    </section>
  )
}

function ProgressData({ exerciseId, days }) {
  const [points, setPoints] = useState(null)
  const [error, setError] = useState(null)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    const controller = new AbortController()
    async function load() {
      if (controller.signal.aborted) return
      try {
        const data = await getExerciseProgress(exerciseId, { signal: controller.signal })
        // A cancelled request can still resolve if the response is already being read.
        if (controller.signal.aborted) return
        if (!Array.isArray(data)) {
          throw new Error('Progress data could not be read. Please try again.')
        }
        setError(null)
        setPoints(aggregateProgress(data))
      } catch (err) {
        if (err?.name === 'AbortError' || controller.signal.aborted) return
        setError(err instanceof TypeError
          ? 'Cannot reach the server. Check your connection and try again.'
          : err?.message || 'Failed to load progress.')
      }
    }
    queueMicrotask(load)
    return () => controller.abort()
  }, [exerciseId, retryCount])

  function handleRetry() {
    setError(null)
    setPoints(null)
    setRetryCount((count) => count + 1)
  }

  if (error) {
    return (
      <div className="collection-error-row">
        <p role="alert" className="error-message">{error}</p>
        <button type="button" className="retry-button" onClick={handleRetry}>
          Retry
        </button>
      </div>
    )
  }
  if (points === null) return <p role="status" className="status-message">Loading progress…</p>
  if (points.length === 0) return <p role="status" className="status-message">Log a workout for this exercise to see your progress.</p>

  const visiblePoints = filterProgress(points, days)
  if (visiblePoints.length === 0) {
    return <p role="status" className="status-message">No workouts in this range. Choose a longer range to see your progress.</p>
  }
  return <ProgressPlot key={days ?? 'all'} points={visiblePoints} />
}

function repsLabel(point) {
  return point.reps === null ? 'Reps unavailable' : point.reps + ' reps'
}

function ProgressPlot({ points }) {
  const container = useRef(null)
  const viewport = useRef(null)
  const pointButtons = useRef([])
  const [width, setWidth] = useState(0)
  const [hoveredIndex, setHoveredIndex] = useState(null)
  const [focusedIndex, setFocusedIndex] = useState(null)
  const [selectedIndex, setSelectedIndex] = useState(null)

  useLayoutEffect(() => {
    const node = container.current
    if (!node || typeof ResizeObserver !== 'function') return
    const observer = new ResizeObserver(([entry]) => setWidth(Math.floor(entry.contentRect.width)))
    observer.observe(node)
    return () => observer.disconnect()
  }, [])

  const layout = useMemo(() => layoutProgress(points, width), [points, width])
  const { axisWidth, plotWidth, height, plotTop, plotBottom, markers, dateTicks, weightTicks } = layout
  const clampIndex = (idx) => (idx != null && idx < markers.length ? idx : null)
  const safeHovered = clampIndex(hoveredIndex)
  const safeFocused = clampIndex(focusedIndex)
  const safeSelected = clampIndex(selectedIndex)
  const activeIndex = safeHovered ?? safeFocused ?? safeSelected
  const active = markers[activeIndex]
  const tabStop = safeFocused ?? safeSelected ?? markers.length - 1
  const scrolls = width > 0 && plotWidth + axisWidth > width

  useLayoutEffect(() => {
    // Open dense histories at the newest records.
    const element = viewport.current
    if (!element) return
    element.scrollLeft = element.scrollWidth - element.clientWidth
  }, [plotWidth, width])

  function moveFocus(event, index) {
    const destinations = {
      ArrowLeft: Math.max(0, index - 1),
      ArrowRight: Math.min(markers.length - 1, index + 1),
      Home: 0,
      End: markers.length - 1,
    }
    if (!Object.hasOwn(destinations, event.key)) return
    event.preventDefault()
    pointButtons.current[destinations[event.key]]?.focus()
  }

  return (
    <>
      <div className="exercise-progress__plot" ref={container}>
        <svg aria-hidden="true" focusable="false" width={axisWidth} height={height}
          className="exercise-progress__axis">
          <text x={axisWidth - 7} y="12" textAnchor="end">kg</text>
          {weightTicks.map(tick => (
            <text key={tick.value} x={axisWidth - 7} y={tick.y} textAnchor="end" dominantBaseline="central">
              {tick.label}
            </text>
          ))}
        </svg>
        <div className="exercise-progress__viewport" ref={viewport} tabIndex={-1}>
          <div className="exercise-progress__canvas" style={{ width: plotWidth }}>
            <svg aria-hidden="true" focusable="false" width={plotWidth} height={height}
              className="exercise-progress__axis">
              {weightTicks.map(tick => (
                <line key={tick.value} className="exercise-progress__grid" x1="0" y1={tick.y}
                  x2={plotWidth} y2={tick.y} />
              ))}
              <line className="exercise-progress__grid" x1="0" y1={plotBottom} x2={plotWidth} y2={plotBottom} />
              {active && (
                <line className="exercise-progress__guide" x1={active.x} y1={plotTop}
                  x2={active.x} y2={plotBottom} />
              )}
              {markers.length > 1 && (
                <polyline className="exercise-progress__line" fill="none"
                  points={markers.map(point => point.x + ',' + point.y).join(' ')} />
              )}
              {markers.map((point, index) => (
                <circle key={point.day} className="exercise-progress__marker" cx={point.x} cy={point.y}
                  r={index === activeIndex ? 6 : 4} />
              ))}
              {dateTicks.map(tick => (
                <text key={tick.x} x={tick.x} y={height - 8} textAnchor="middle">{tick.label}</text>
              ))}
            </svg>
            {markers.map((point, index) => (
              <button key={point.day} type="button" className="exercise-progress__point"
                ref={node => { pointButtons.current[index] = node }}
                style={{ left: point.x, top: point.y }}
                tabIndex={index === tabStop ? 0 : -1} aria-pressed={index === selectedIndex}
                aria-label={formatProgressDate(point.day) + ', ' + point.weight + ' kg, ' + repsLabel(point)}
                onPointerEnter={event => { if (event.pointerType === 'mouse') setHoveredIndex(index) }}
                onPointerLeave={() => setHoveredIndex(null)}
                onFocus={() => setFocusedIndex(index)} onBlur={() => setFocusedIndex(null)}
                onKeyDown={event => moveFocus(event, index)}
                onClick={() => setSelectedIndex(index === selectedIndex ? null : index)} />
            ))}
          </div>
        </div>
      </div>
      <p className="exercise-progress__axis-note">
        Workout dates are evenly spaced.{scrolls && ' Scroll for earlier dates.'}
      </p>
      <div className="exercise-progress__detail" role="status">
        {active ? (
          <>
            <time dateTime={active.date}>{formatProgressDate(active.day)}</time>
            <strong>{active.weight} kg</strong>
            <span>{repsLabel(active)}</span>
          </>
        ) : <span>Focus, hover over, or tap a point for details.</span>}
      </div>
    </>
  )
}
