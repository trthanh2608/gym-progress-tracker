import BodyWeightForm from './BodyWeightForm'
import BodyWeightHistory from './BodyWeightHistory'
import useTrackerCollection from '../hooks/useTrackerCollection'
import { getBodyWeightLogs } from '../services/api'
import { sortLogsByDate } from '../utils/logMeasurements'

function BodyWeightTracker() {
  const bodyWeights = useTrackerCollection(getBodyWeightLogs, sortLogsByDate)

  return (
    <div className="body-weight-tracker">
      <BodyWeightForm onWeightAdded={bodyWeights.refresh} />
      <BodyWeightHistory collection={bodyWeights} />
    </div>
  )
}

export default BodyWeightTracker
