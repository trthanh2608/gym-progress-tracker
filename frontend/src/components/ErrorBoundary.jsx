import { Component } from 'react'
import './ErrorBoundary.css'

class ErrorBoundary extends Component {
  constructor(props) {
    super(props)
    this.state = { hasError: false }
  }

  static getDerivedStateFromError() {
    return { hasError: true }
  }

  componentDidCatch(error) {
    // Log only the sanitized error name; avoid messages, stacks, or user/session data.
    const errorName = typeof error?.name === 'string' && error.name ? error.name : 'Error'
    console.error('Application render error:', errorName)
  }

  handleReload = () => {
    if (typeof this.props.onReload === 'function') {
      this.props.onReload()
      return
    }
    window.location.reload()
  }

  render() {
    if (this.state.hasError) {
      return (
        <main className="error-boundary-shell" aria-labelledby="error-boundary-title">
          <section className="error-boundary-card" role="alert">
            <h1 id="error-boundary-title" className="error-boundary-title">
              Something went wrong
            </h1>
            <p className="error-boundary-message">
              An unexpected error occurred while displaying this page. Reload the page to continue.
            </p>
            <button type="button" className="error-boundary-action" onClick={this.handleReload}>
              Reload page
            </button>
          </section>
        </main>
      )
    }

    return this.props.children
  }
}

export default ErrorBoundary
