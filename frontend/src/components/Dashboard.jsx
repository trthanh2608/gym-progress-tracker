import { useMemo } from 'react'
import { prepareBodyWeightTrend, summarizeWorkouts } from '../utils/dashboardMetrics'
import { nutritionLabels } from '../utils/logMeasurements'
import BodyWeightTrendChart from './BodyWeightTrendChart'
import DailyNutritionSummary from './DailyNutritionSummary'
import WorkoutInsights from './WorkoutInsights'
import './Dashboard.css'

const EMPTY_COLLECTION = { records: [], loading: false, error: null, refresh: () => {} }

function SummaryCard({ title, resource, description, children }) {
  return (
    <article className="dashboard-card" aria-busy={resource.loading}>
      <h3>{title}</h3>
      {resource.loading ? (
        <p className="dashboard-state" role="status">Loading {description}…</p>
      ) : resource.error ? (
        <>
          <p className="dashboard-error" role="alert">Could not load {description}.</p>
          <button
            type="button"
            className="dashboard-retry"
            aria-label={'Retry ' + description}
            onClick={() => resource.refresh()}
          >
            Retry
          </button>
        </>
      ) : children}
    </article>
  )
}

export default function Dashboard({
  workouts,
  workoutHistory = EMPTY_COLLECTION,
  bodyWeights,
  nutrition,
}) {
  const bodyWeightTrend = useMemo(
    () => prepareBodyWeightTrend(bodyWeights.records),
    [bodyWeights.records],
  )
  const latestWeight = bodyWeightTrend.latest
  const latestNutrition = nutrition.records[0]
  const workoutStats = useMemo(
    () => summarizeWorkouts(workouts.records, workoutHistory.records),
    [workouts.records, workoutHistory.records],
  )

  return (
    <section className="dashboard-section" aria-labelledby="dashboard-title">
      <h2 className="dashboard-title" id="dashboard-title">Dashboard Overview</h2>

      <div className="dashboard-grid">
        <SummaryCard title="Total Workouts" resource={workouts} description="workouts">
          <p className="dashboard-value">{workoutStats.totalLogs}</p>
          <span className="dashboard-date">{workoutStats.logsThisWeek} logged this week</span>
        </SummaryCard>

        <SummaryCard title="Latest Body Weight" resource={bodyWeights} description="body weight">
          {latestWeight ? (
            <>
              <p className="dashboard-value">{latestWeight.weight} kg</p>
              <time className="dashboard-date" dateTime={latestWeight.date}>{latestWeight.date}</time>
            </>
          ) : (
            <p className="dashboard-state">
              {bodyWeights.records.length ? 'No valid dated weight measurements.' : 'No weight logged yet.'}
            </p>
          )}
        </SummaryCard>

        <SummaryCard title="Latest Nutrition" resource={nutrition} description="nutrition">
          {latestNutrition?.logDate ? (
            <>
              <ul className="dashboard-nutrients">
                {nutritionLabels(latestNutrition).map(label => <li key={label}>{label}</li>)}
              </ul>
              <span className="dashboard-date">
                Latest entry · <time dateTime={latestNutrition.logDate}>{latestNutrition.logDate}</time>
              </span>
            </>
          ) : (
            <p className="dashboard-state">
              {latestNutrition ? 'No dated nutrition records.' : 'No nutrition logged yet.'}
            </p>
          )}
        </SummaryCard>
      </div>

      <div className="dashboard-visuals">
        <BodyWeightTrendChart bodyWeights={bodyWeights} trend={bodyWeightTrend} />

        <div className="dashboard-insights-grid">
          <DailyNutritionSummary nutrition={nutrition} />
          <WorkoutInsights
            workouts={workouts}
            workoutHistory={workoutHistory}
            stats={workoutStats}
          />
        </div>
      </div>
    </section>
  )
}
