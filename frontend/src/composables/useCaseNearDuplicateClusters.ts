import { ref } from 'vue'
import { listSimilarClusters, type CaseCluster, type CaseClusterQuery } from '@/api/case'

/**
 * Near-duplicate clusters of the review queue (read-only view state).
 *
 * The grouping rule and the similarity cut live on the server, so this piece
 * only carries the toggle state and one request per opening: a closed panel
 * never calls the endpoint, and two openings in a row reuse the in-flight
 * request instead of firing a second one.
 */
export function useCaseNearDuplicateClusters() {
  const open = ref(false)
  const loading = ref(false)
  const failed = ref(false)
  const clusters = ref<CaseCluster[]>([])
  let inFlight: Promise<void> | null = null

  /** One request source for the panel; a second call while one is in flight joins it. */
  async function load(query: CaseClusterQuery): Promise<void> {
    if (inFlight) return inFlight
    loading.value = true
    failed.value = false
    inFlight = listSimilarClusters(query)
      .then((rows) => {
        clusters.value = Array.isArray(rows) ? rows : []
      })
      .catch(() => {
        clusters.value = []
        failed.value = true
      })
      .finally(() => {
        loading.value = false
        inFlight = null
      })
    return inFlight
  }

  /** Opening asks for the clusters; closing only drops the view state (no request). */
  async function setOpen(next: boolean, query: CaseClusterQuery): Promise<void> {
    open.value = next
    if (!next) {
      clusters.value = []
      failed.value = false
      return
    }
    await load(query)
  }

  /** Re-reads the panel when the surrounding screening changed while it stays open. */
  async function reload(query: CaseClusterQuery): Promise<void> {
    if (!open.value) return
    await load(query)
  }

  return { open, loading, failed, clusters, load, setOpen, reload }
}
