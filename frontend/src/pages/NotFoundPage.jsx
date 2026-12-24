import { Link } from 'react-router-dom'

export default function NotFoundPage() {
  return (
    <div className="text-center py-20">
      <h1 className="kb-display text-2xl font-semibold">Page not found</h1>
      <Link to="/" className="mt-4 inline-block text-accent-text hover:underline">Back to home</Link>
    </div>
  )
}
