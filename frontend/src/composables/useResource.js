import { ref } from 'vue'

export function useResource(loader) {
  const data = ref(null)
  const loading = ref(false)
  const error = ref(null)
  const loaded = ref(false)
  let requestId = 0

  async function load(...args) {
    const current = ++requestId
    loading.value = true
    error.value = null
    try {
      const result = await loader(...args)
      if (current === requestId) {
        data.value = result
        loaded.value = true
      }
      return result
    } catch (caught) {
      if (current === requestId) {
        error.value = caught
        data.value = null
      }
      return null
    } finally {
      if (current === requestId) loading.value = false
    }
  }

  function reset() {
    requestId += 1
    data.value = null
    error.value = null
    loading.value = false
    loaded.value = false
  }

  return { data, loading, error, loaded, load, reset }
}
