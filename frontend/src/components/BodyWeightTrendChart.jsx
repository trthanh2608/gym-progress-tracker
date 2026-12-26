import { useId, useLayoutEffect, useMemo, useRef, useState } from 'react'
import { formatChartDate, formatMetricValue, layoutBodyWeightChart, prepareBodyWeightTrend } from '../utils/dashboardMetrics'
import './BodyWeightTrendChart.css'

function formatDeltaLabel(delta) {
  if (delta === null) return null
  if (delta === 0) return '0 kg change'
  const sign = delta > 0 ? '+' : ''
  return `${sign}${formatMetricValue(delta)} kg change`
}

function TrendPlot({ trend }) {
  const areaGradientId = `bw-area-${useId().replace(/[^a-zA-Z0-9_-]/g, '')}`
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

  const layout = useMemo(
    () => layoutBodyWeightChart(trend.points, width),
    [trend.points, width],
  )

  useLayoutEffect(() => {
    const element = viewport.current
    if (!element) return
    element.scrollLeft = element.scrollWidth - element.clientWidth
  }, [layout?.plotWidth, width])

  if (!layout) return null

  const { axisWidth, plotWidth, height, plotTop, plotBottom, markers, dateTicks, weightTicks } = layout
  const clampIndex = (idx) => (idx != null && idx < markers.length ? idx : null)
  const safeHovered = clampIndex(hoveredIndex)
  const safeFocused = clampIndex(focusedIndex)
  const safeSelected = clampIndex(selectedIndex)
  const activeIndex = safeHovered ?? safeFocused ?? safeSelected
  const active = markers[activeIndex]
  const tabStop = safeFocused ?? safeSelected ?? markers.length - 1
  const scrolls = width > 0 && plotWidth + axisWidth > width
  const polylinePoints = markers.length > 1
    ? markers.map((point) => `${point.x},${point.y}`).join(' ')
    : ''
  const areaPoints = markers.length > 1
    ? `${markers[0].x},${plotBottom} ${polylinePoints} ${markers[markers.length - 1].x},${plotBottom}`
    : ''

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
      <div className="body-weight-chart__plot" ref={container}>
        <svg
          aria-hidden="true"
          focusable="false"
          width={axisWidth}
          height={height}
          className="body-weight-chart__axis"
        >
          <text x={axisWidth - 7} y="12" textAnchor="end">kg</text>
          {weightTicks.map((tick) => (
            <text
              key={tick.value}
              x={axisWidth - 7}
              y={tick.y}
              textAnchor="end"
              dominantBaseline="central"
            >
              {tick.label}
            </text>
          ))}
        </svg>

        <div className="body-weight-chart__viewport" ref={viewport} tabIndex={-1}>
          <div className="body-weight-chart__canvas" style={{ width: plotWidth }}>
            <svg
              aria-hidden="true"
              focusable="false"
              width={plotWidth}
              height={height}
              className="body-weight-chart__axis"
            >
              {markers.length > 1 && (
                <defs>
                  <linearGradient id={areaGradientId} x1="0" y1="0" x2="0" y2="1">
                    <stop offset="0%" className="body-weight-chart__area-stop-start" />
                    <stop offset="100%" className="body-weight-chart__area-stop-end" />
                  </linearGradient>
                </defs>
              )}
              {weightTicks.map((tick) => (
                <line
                  key={tick.value}
                  className="body-weight-chart__grid"
                  x1="0"
                  y1={tick.y}
                  x2={plotWidth}
                  y2={tick.y}
                />
              ))}
              <line
                className="body-weight-chart__grid body-weight-chart__baseline"
                x1="0"
                y1={plotBottom}
                x2={plotWidth}
                y2={plotBottom}
              />
              {active && (
                <line
                  className="body-weight-chart__guide"
                  x1={active.x}
                  y1={plotTop}
                  x2={active.x}
                  y2={plotBottom}
                />
              )}
              {markers.length > 1 && (
                <>
                  <polygon
                    className="body-weight-chart__area"
                    fill={`url(#${areaGradientId})`}
                    points={areaPoints}
                  />
                  <polyline
                    className="body-weight-chart__line"
                    fill="none"
                    points={polylinePoints}
                  />
                </>
              )}
              {active && (
                <circle
                  className="body-weight-chart__marker-halo"
                  cx={active.x}
                  cy={active.y}
                  r={11}
                />
              )}
              {markers.map((point, index) => (
                <circle
                  key={point.day}
                  className={
                    index === activeIndex
                      ? 'body-weight-chart__marker body-weight-chart__marker--active'
                      : 'body-weight-chart__marker'
                  }
                  cx={point.x}
                  cy={point.y}
                  r={index === activeIndex ? 6 : 4}
                />
              ))}
              {dateTicks.map((tick) => (
                <text key={tick.x} x={tick.x} y={height - 8} textAnchor="middle">
                  {tick.label}
                </text>
              ))}
            </svg>

            {markers.map((point, index) => (
              <button
                key={point.day}
                type="button"
                className="body-weight-chart__point"
                ref={(node) => { pointButtons.current[index] = node }}
                style={{ left: point.x, top: point.y }}
                tabIndex={index === tabStop ? 0 : -1}
                aria-pressed={index === selectedIndex}
                aria-label={`${formatChartDate(point.day)}, ${point.weight} kg`}
                onPointerEnter={(event) => {
                  if (event.pointerType === 'mouse') setHoveredIndex(index)
                }}
                onPointerLeave={() => setHoveredIndex(null)}
                onFocus={() => setFocusedIndex(index)}
                onBlur={() => setFocusedIndex(null)}
                onKeyDown={(event) => moveFocus(event, index)}
                onClick={() => setSelectedIndex(index === selectedIndex ? null : index)}
              />
            ))}
          </div>
        </div>
      </div>

      <p className="body-weight-chart__note">
        Chronological weigh-ins ({markers.length} {markers.length === 1 ? 'day' : 'days'}).
        {scrolls ? ' Scroll horizontally for earlier entries.' : ''}
      </p>

      <div className="body-weight-chart__detail" role="status">
        {active ? (
          <>
            <time dateTime={active.date}>{formatChartDate(active.day)}</time>
            <strong>{active.weight} kg</strong>
          </>
        ) : (
          <span>Focus, hover over, or tap a point for weight details.</span>
        )}
      </div>
    </>
  )
}

export default function BodyWeightTrendChart({ bodyWeights, trend: providedTrend }) {
  const headingId = useId()
  const computedTrend = useMemo(
    () => (providedTrend ? null : prepareBodyWeightTrend(bodyWeights.records)),
    [providedTrend, bodyWeights.records],
  )
  const trend = providedTrend ?? computedTrend
  const deltaLabel = formatDeltaLabel(trend.delta)

  return (
    <section
      className="dashboard-panel body-weight-chart-panel"
      aria-labelledby={headingId}
      aria-busy={bodyWeights.loading}
    >
      <div className="dashboard-panel-header">
        <div>
          <h3 id={headingId}>Body Weight Trend</h3>
          <p className="dashboard-panel-subtitle">Latest recorded body weight per day (kg)</p>
        </div>

        {trend.points.length > 0 && !bodyWeights.loading && !bodyWeights.error && (
          <div className="body-weight-chart__badges">
            <span className="dashboard-pill">
              Latest: <strong>{trend.latest.weight} kg</strong>
            </span>
            {deltaLabel && (
              <span className="dashboard-pill">{deltaLabel}</span>
            )}
          </div>
        )}
      </div>

      {bodyWeights.loading ? (
        <p className="dashboard-state" role="status">Loading body weight trend…</p>
      ) : bodyWeights.error ? (
        <div className="collection-error-row">
          <p className="dashboard-error" role="alert">Could not load body weight trend.</p>
          <button
            type="button"
            className="dashboard-retry"
            aria-label="Retry body weight trend"
            onClick={() => bodyWeights.refresh()}
          >
            Retry
          </button>
        </div>
      ) : trend.points.length === 0 ? (
        <p className="dashboard-state">
          {bodyWeights.records.length > 0
            ? 'No valid dated body weight entries to chart yet.'
            : 'Log a body weight measurement to view your trend.'}
        </p>
      ) : (
        <>
          <p className="body-weight-chart__summary">
            {trend.points.length === 1
              ? `1 dated measurement on ${trend.latest.date}: ${trend.latest.weight} kg.`
              : `Recorded from ${trend.earliest.date} (${trend.earliest.weight} kg) to ${trend.latest.date} (${trend.latest.weight} kg), range ${trend.minWeight} to ${trend.maxWeight} kg (${deltaLabel}).`}
          </p>
          <TrendPlot trend={trend} />
        </>
      )}
    </section>
  )
}
