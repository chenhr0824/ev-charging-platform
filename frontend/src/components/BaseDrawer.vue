<script setup>
import { nextTick, onBeforeUnmount, ref, useId, useSlots, watch } from 'vue'
import AppIcon from './AppIcon.vue'

const props = defineProps({
  open: { type: Boolean, default: false },
  title: { type: String, default: '详情' }
})
const emit = defineEmits(['close'])
const slots = useSlots()
const panel = ref(null)
const titleId = useId()
let lastFocus = null

const focusableSelector = 'button:not([disabled]), [href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])'

function focusables() {
  if (!panel.value) return []
  return Array.from(panel.value.querySelectorAll(focusableSelector)).filter((node) => node.offsetParent !== null)
}

function onKeydown(event) {
  if (event.key === 'Escape') {
    event.stopPropagation()
    emit('close')
    return
  }
  if (event.key !== 'Tab') return
  const nodes = focusables()
  if (!nodes.length) return
  const first = nodes[0]
  const last = nodes[nodes.length - 1]
  if (event.shiftKey && document.activeElement === first) {
    event.preventDefault()
    last.focus()
  } else if (!event.shiftKey && document.activeElement === last) {
    event.preventDefault()
    first.focus()
  }
}

function lockScroll(locked) {
  document.body.classList.toggle('no-scroll', locked)
}

function onDocumentKeydown(event) {
  if (event.key === 'Escape') emit('close')
}

watch(() => props.open, async (open) => {
  if (open) {
    lastFocus = document.activeElement
    lockScroll(true)
    document.addEventListener('keydown', onDocumentKeydown)
    await nextTick()
    const target = panel.value?.querySelector('[data-autofocus]') ?? focusables()[0]
    target?.focus?.()
  } else {
    lockScroll(false)
    document.removeEventListener('keydown', onDocumentKeydown)
    if (lastFocus?.focus) lastFocus.focus()
    lastFocus = null
  }
})

onBeforeUnmount(() => {
  document.removeEventListener('keydown', onDocumentKeydown)
  lockScroll(false)
})
</script>

<template>
  <Teleport to="body">
    <div class="scrim" :class="{ open }" @click="emit('close')" />
    <aside ref="panel" class="drawer" :class="{ open }" role="dialog" aria-modal="true"
      :aria-labelledby="titleId" :aria-hidden="open ? 'false' : 'true'" :inert="!open" @keydown="onKeydown">
      <div class="drawer-head">
        <h3 :id="titleId">{{ title }}</h3>
        <button class="icon-btn" type="button" aria-label="关闭" @click="emit('close')">
          <AppIcon name="close" />
        </button>
      </div>
      <div class="drawer-body"><slot /></div>
      <div v-if="slots.foot" class="drawer-foot"><slot name="foot" /></div>
    </aside>
  </Teleport>
</template>
