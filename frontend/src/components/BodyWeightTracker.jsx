import { useState } from 'react'
import BodyWeightForm from './BodyWeightForm'
import BodyWeightHistory from './BodyWeightHistory'

function BodyWeightTracker() {
  const [refreshKey, setRefreshKey] = useState(0)

  const handleWeightAdded = () => {
    setRefreshKey((prev) => prev + 1)
  }

  return (
    <div className="body-weight-tracker">
      <BodyWeightForm onWeightAdded={handleWeightAdded} />
      <BodyWeightHistory refreshKey={refreshKey} />
    </div>
  )
}

export default BodyWeightTracker
