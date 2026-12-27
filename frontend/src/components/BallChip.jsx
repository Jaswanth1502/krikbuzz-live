import { ballTone } from '../utils/cricket.js'

export default function BallChip({ label }) {
  return (
    <span className={`inline-flex h-7 min-w-7 items-center justify-center rounded-full px-1.5 text-xs font-bold ${ballTone(label)}`}>
      {label === '0' ? '•' : label}
    </span>
  )
}
