interface BadgeProps {
  variant?: 'default' | 'success' | 'warning' | 'danger' | 'info'
  children: React.ReactNode
  className?: string
}

const variants = {
  default: 'bg-gray-100 dark:bg-gray-800 text-gray-700 dark:text-gray-300 ring-gray-500/20',
  // Status colours come from the theme tokens (ok / warn / bad), so they match in every theme.
  success: 'bg-ok-soft text-ok ring-ok/20',
  warning: 'bg-warn-soft text-warn ring-warn/20',
  danger:  'bg-bad-soft text-bad ring-bad/20',
  info:    'bg-brand-50 dark:bg-brand-950 text-brand-600 dark:text-brand-300 ring-brand-500/20',
}

export function Badge({ variant = 'default', className = '', children }: BadgeProps) {
  return (
    <span className={`inline-flex items-center rounded-full px-2 py-0.5 text-xs font-medium ring-1 ring-inset ${variants[variant]} ${className}`}>
      {children}
    </span>
  )
}
