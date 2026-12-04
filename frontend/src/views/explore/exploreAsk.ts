/**
 * Exploration face binding of the shared clarify folding.
 *
 * The frame layout and the folding rule live in one place
 * (`@/utils/clarifyAsk`) because the generation progress face reads the same
 * frames; this module only keeps the exploration-facing names used by the
 * detail page and its contract test.
 */
export { CLARIFY_ANSWER_FRAME_SUMMARY as EXPLORE_ANSWER_FRAME_SUMMARY } from '@/utils/clarifyAsk'
export { latestClarifyAsk as latestExploreAsk } from '@/utils/clarifyAsk'
