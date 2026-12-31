package io.github.rickybrent.minimal_symlayer_keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment

/**
 * 메모 목록: every quick memo (emoji key + N) in full, newest first, with when and where it was
 * saved. The picker shows two lines of each; this is the place to read them.
 */
class MemosFragment : Fragment() {
	private lateinit var column: LinearLayout

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
		val ctx = requireContext()
		val dp = resources.displayMetrics.density
		column = LinearLayout(ctx).apply {
			orientation = LinearLayout.VERTICAL
			setPadding((20 * dp).toInt(), (16 * dp).toInt(), (16 * dp).toInt(), (32 * dp).toInt())
		}
		return ScrollView(ctx).apply { addView(column) }
	}

	override fun onResume() {
		super.onResume()
		// Memos may have been added from the keyboard while this screen was in the background.
		fill()
	}

	private fun fill() {
		val ctx = requireContext()
		val dp = resources.displayMetrics.density
		fun px(v: Int) = (v * dp).toInt()
		val ink = ContextCompat.getColor(ctx, R.color.ink)
		fun text(s: String, sp: Float) = TextView(ctx).apply {
			text = s
			setTextColor(ink)
			setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
			setLineSpacing(0f, 1.15f)
		}
		fun button(label: String, onClick: () -> Unit) =
			androidx.appcompat.widget.AppCompatButton(ContextThemeWrapper(ctx, R.style.Eink_Button), null, 0).apply {
				text = label
				setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
				minHeight = px(44)
				minimumHeight = px(44)
				minWidth = px(64)
				minimumWidth = px(64)
				setOnClickListener { onClick() }
			}

		val store = QuickMemos(ctx)
		val memos = store.load()
		column.removeAllViews()
		if (memos.isEmpty()) {
			column.addView(text("저장한 메모가 없어요.\n\n글을 쓰는 곳에서 이모지 키를 누른 채 N을 누르면 메모 칸이 열려요. 거기에 쓰고 Enter를 누르면 저장돼요.", 16f))
			return
		}
		column.addView(text("메모 ${memos.size}개 · 새 메모는 이모지 키 + N으로 써요", 15f))
		if (memos.any { it.lat != null && it.lng != null }) {
			column.addView(button("쓴 곳을 지도로 보기") {
				parentFragmentManager.beginTransaction()
					.replace(R.id.settings, MemoMapFragment().apply { arguments = Bundle().apply { putString(SettingsActivity.ARG_TITLE, "메모 지도") } })
					.addToBackStack(null)
					.commit()
			}, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(10) })
		}
		for (memo in memos) {
			val card = LinearLayout(ctx).apply {
				orientation = LinearLayout.VERTICAL
				setBackgroundResource(R.drawable.eink_row)
				setPadding(0, px(14), 0, px(12))
			}
			card.addView(text(memo.text, 17f).apply { setTextIsSelectable(true) })
			val details = memo.details()
			if (details.isNotEmpty()) {
				card.addView(text(details, 14f), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(6) })
			}
			val buttons = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
			fun addButton(b: View) = buttons.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = px(8) })
			addButton(button("복사") {
				ContextCompat.getSystemService(ctx, ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("메모", memo.text))
				Toast.makeText(ctx, "복사했어요", Toast.LENGTH_SHORT).show()
			})
			addButton(button("수정") {
				val edit = androidx.appcompat.widget.AppCompatEditText(ctx).apply {
					setText(memo.text)
					setSelection(memo.text.length)
					setTextColor(ink)
					setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
					setBackgroundResource(R.drawable.eink_box)
					setPadding(px(12), px(10), px(12), px(10))
					minLines = 2
					maxLines = 8
					gravity = android.view.Gravity.TOP or android.view.Gravity.START
				}
				val box = android.widget.FrameLayout(ctx).apply {
					setPadding(px(20), px(12), px(20), 0)
					addView(edit)
				}
				val dialog = AlertDialog.Builder(ctx, R.style.AlertDialogTheme)
					.setTitle("메모 수정")
					.setView(box)
					.setPositiveButton("저장") { _, _ ->
						// The time and place stay as they were: they say when and where it was first written.
						val changed = edit.text?.toString()?.trim().orEmpty()
						if (changed.isNotEmpty() && changed != memo.text) {
							store.update(memo) { it.copy(text = changed) }
							fill()
						}
					}
					.setNegativeButton("취소", null)
					.create()
				dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
				dialog.show()
				edit.requestFocus()
			})
			if (memo.lat != null && memo.lng != null) {
				addButton(button("지도") {
					try {
						startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${memo.lat},${memo.lng}?q=${memo.lat},${memo.lng}")))
					} catch (e: Exception) {
						Toast.makeText(ctx, "지도를 열 앱이 없어요", Toast.LENGTH_SHORT).show()
					}
				})
			}
			addButton(button("삭제") {
				AlertDialog.Builder(ctx, R.style.AlertDialogTheme)
					.setMessage("이 메모를 지울까요?\n\n${memo.text.take(80)}")
					.setPositiveButton("삭제") { _, _ ->
						store.remove(memo)
						fill()
					}
					.setNegativeButton("취소", null)
					.show()
			})
			card.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(10) })
			column.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(8) })
		}
	}
}
