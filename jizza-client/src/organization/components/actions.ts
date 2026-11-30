import type { SeatEntry, UnitNode } from '@/organization/model/chart'

/** What the person may do on the chart, and what each button opens. Buttons are left out when not allowed. */
export interface ChartActions {
  /** Add, rename, move and archive units; choose a head seat (org_tree_manage). */
  canTree: boolean
  /** Add seats, seat people, invite and hand over (org_seats_manage). */
  canSeats: boolean
  addUnit: (node: UnitNode) => void
  renameUnit: (node: UnitNode) => void
  moveUnit: (node: UnitNode) => void
  archiveUnit: (node: UnitNode) => void
  addSeat: (node: UnitNode) => void
  makeHead: (node: UnitNode, entry: SeatEntry) => void
  seatPerson: (entry: SeatEntry) => void
  handOver: (entry: SeatEntry) => void
}
