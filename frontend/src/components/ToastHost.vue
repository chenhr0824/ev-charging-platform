<script setup>
import { dismissToast, runToastAction, toasts } from '../composables/useToast.js'
import AppIcon from './AppIcon.vue'
</script>

<template>
  <div class="toast-wrap" aria-live="polite">
    <div v-for="toast in toasts" :key="toast.id" class="toast" role="status">
      <AppIcon name="check" />
      <span>{{ toast.message }}</span>
      <button v-if="toast.onAction" class="undo" type="button" @click="runToastAction(toast)">
        {{ toast.actionLabel }}
      </button>
      <button class="toast-close" type="button" aria-label="关闭提示" @click="dismissToast(toast.id)">
        <AppIcon name="close" :size="14" />
      </button>
    </div>
  </div>
</template>
