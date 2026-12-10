import { type ReactNode } from 'react'
import { type LucideIcon } from 'lucide-react'

interface PageHeaderProps {
  /** Kept for the menu and older callers; the header itself shows no icon tile (redesign 2026-12). */
  icon?: LucideIcon
  title: string
  /** One line on what the page is for. */
  description?: string
  /** Small pills beside the title, such as "You: CEO" or "View only", in place of banners. */
  badges?: ReactNode
  actions?: ReactNode
}

/**
 * The top of every page: a strong title, optional pills that say who you are here, one line on what the
 * page is for, and the page's main actions on the right. No icon tile and no banners below it.
 */
export function PageHeader({ title, description, badges, actions }: PageHeaderProps) {
  return (
    <div className="mb-5 flex flex-wrap items-start gap-x-4 gap-y-3">
      <div className="min-w-0 flex-1 basis-[22rem]">
        <div className="flex flex-wrap items-center gap-2.5">
          <h1 className="text-[1.75rem] font-bold leading-tight tracking-tight text-gray-900 dark:text-gray-50">{title}</h1>
          {badges}
        </div>
        {description && <p className="mt-1 text-[0.95rem] text-gray-600 dark:text-gray-400">{description}</p>}
      </div>
      {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
    </div>
  )
}
