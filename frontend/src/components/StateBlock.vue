<script setup>
import { computed } from 'vue'
import AppIcon from './AppIcon.vue'

const props = defineProps({
  kind: { type: String, default: 'empty' },
  title: { type: String, required: true },
  message: { type: String, default: '' },
  actionLabel: { type: String, default: '' },
  icon: { type: String, default: '' }
})
defineEmits(['action'])

const iconName = computed(() => props.icon || (props.kind === 'error' ? 'alert' : props.kind === 'locked' ? 'lock' : 'inbox'))
</script>

<template>
  <div class="state" :class="{ 'state-error': kind === 'error' }">
    <AppIcon :name="iconName" :size="36" />
    <b>{{ title }}</b>
    <p v-if="message">{{ message }}</p>
    <button v-if="actionLabel" class="btn btn-sm" type="button" @click="$emit('action')">{{ actionLabel }}</button>
  </div>
</template>
