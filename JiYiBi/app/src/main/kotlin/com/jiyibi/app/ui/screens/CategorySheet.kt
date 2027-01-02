package com.jiyibi.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jiyibi.app.ui.Ledger
import com.jiyibi.app.ui.components.DsChip
import com.jiyibi.app.ui.components.DsTextField
import com.jiyibi.app.ui.components.Hairline
import com.jiyibi.app.ui.theme.Ds
import dev.chrisbanes.haze.HazeState

/**
 * 分类管理面板：支出 / 收入两组切换，列表展示，支持新增、重命名、删除（二次确认）、上移 / 下移。
 * 分类数据全部来自 [Ledger]，增删改由 Ledger 统一持久化；这里只做输入与校验反馈。
 */
@Composable
fun CategorySheet(
  haze: HazeState,
  onDismiss: () -> Unit,
) {
  var income by remember { mutableStateOf(false) }
  var newName by remember { mutableStateOf("") }
  var addError by remember { mutableStateOf<String?>(null) }
  var editing by remember { mutableStateOf<String?>(null) }
  var renameText by remember { mutableStateOf("") }
  var renameError by remember { mutableStateOf<String?>(null) }
  var pendingDelete by remember { mutableStateOf<String?>(null) }

  // 直接读 SnapshotStateList，列表变化时面板自动重组。
  val list = if (income) Ledger.incomeCategories else Ledger.expenseCategories

  fun switchIncome(next: Boolean) {
    income = next
    newName = ""
    addError = null
    editing = null
    renameText = ""
    renameError = null
    pendingDelete = null
  }

  GlassSheet(haze = haze, onDismiss = onDismiss) { close ->
    SheetHeader(
      title = "分类管理",
      subtitle = "自定义支出 / 收入分类，删除后相关流水归入「其他」",
      onClose = close,
    )

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      DsChip(
        text = "支出分类",
        selected = !income,
        onClick = { switchIncome(false) },
        modifier = Modifier.weight(1f),
      )
      DsChip(
        text = "收入分类",
        selected = income,
        onClick = { switchIncome(true) },
        modifier = Modifier.weight(1f),
      )
    }
    Spacer(Modifier.height(14.dp))

    // 新增：输入框 + 添加按钮，校验失败在下方提示。
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
      DsTextField(
        value = newName,
        onValueChange = { if (it.length <= 12) { newName = it; addError = null } },
        placeholder = if (income) "新的收入分类，比如 兼职" else "新的支出分类，比如 宠物",
        modifier = Modifier.weight(1f),
      )
      Box(
        Modifier
          .size(46.dp)
          .clip(RoundedCornerShape(16.dp))
          .background(Ds.primary)
          .clickable {
            if (Ledger.addCategory(newName, income)) {
              newName = ""
              addError = null
            } else {
              addError = "名称不可用：不能为空、超 12 字、含空白或与现有分类重名"
            }
          },
        contentAlignment = Alignment.Center,
      ) {
        Text(text = "加", style = Ds.button, color = Color.White)
      }
    }
    addError?.let {
      Spacer(Modifier.height(6.dp))
      Text(text = it, style = Ds.micro, color = Ds.danger)
    }
    Spacer(Modifier.height(14.dp))

  list.forEachIndexed { index, name ->
    val isOther = name == "其他"
    val canDelete = !isOther && list.size > 1
    val editingThis = editing == name
    val deletingThis = pendingDelete == name

    if (editingThis) {
      // 行内重命名：输入框 + 确认 / 取消。
      SurfaceCard(Modifier.padding(bottom = 10.dp)) {
        Column(Modifier.padding(14.dp)) {
          DsTextField(
            value = renameText,
            onValueChange = { if (it.length <= 12) { renameText = it; renameError = null } },
            placeholder = "新的分类名",
          )
          renameError?.let {
            Spacer(Modifier.height(6.dp))
            Text(text = it, style = Ds.micro, color = Ds.danger)
          }
          Spacer(Modifier.height(10.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
              Modifier
                .weight(1f)
                .height(40.dp)
                .clip(RoundedCornerShape(100.dp))
                .background(Ds.primary)
                .clickable {
                  if (Ledger.renameCategory(name, renameText, income)) {
                    editing = null
                    renameText = ""
                    renameError = null
                  } else {
                    renameError = "名称不可用：不能为空、超 12 字、含空白或重名"
                  }
                },
              contentAlignment = Alignment.Center,
            ) {
              Text(text = "保存", style = Ds.button, color = Color.White)
            }
            Box(
              Modifier
                .weight(1f)
                .height(40.dp)
                .clip(RoundedCornerShape(100.dp))
                .background(Ds.fieldFill)
                .clickable {
                  editing = null
                  renameText = ""
                  renameError = null
                },
              contentAlignment = Alignment.Center,
            ) {
              Text(text = "取消", style = Ds.navLink, color = Ds.ink)
            }
          }
        }
      }
    } else {
      SurfaceCard(Modifier.padding(bottom = 10.dp)) {
        Row(
          Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(Modifier.weight(1f)) {
            Text(
              text = name,
              style = Ds.bodyStrong,
              color = if (isOther) Ds.inkSoft else Ds.ink,
              maxLines = 1,
            )
            if (isOther) {
              Spacer(Modifier.height(2.dp))
              Text(text = "保底分类，不可删除", style = Ds.micro, color = Ds.inkSoft)
            }
          }
          // 上移 / 下移
          MoveButton("↑", enabled = index > 0) { Ledger.moveCategory(name, income, -1) }
          Spacer(Modifier.width(6.dp))
          MoveButton("↓", enabled = index < list.size - 1) { Ledger.moveCategory(name, income, 1) }
          Spacer(Modifier.width(10.dp))
          // 改名
          Box(
            Modifier
              .clip(RoundedCornerShape(100.dp))
              .clickable {
                editing = name
                renameText = name
                renameError = null
                pendingDelete = null
              }
              .padding(horizontal = 10.dp, vertical = 6.dp),
          ) {
            Text(text = "改名", style = Ds.small, color = Ds.primary)
          }
          Spacer(Modifier.width(6.dp))
          // 删除（点第一次进入确认态，点第二次真正删除）
          Box(
            Modifier
              .clip(RoundedCornerShape(100.dp))
              .clickable(enabled = canDelete) {
                if (deletingThis) {
                  Ledger.deleteCategory(name, income)
                  pendingDelete = null
                } else {
                  pendingDelete = name
                }
              }
              .padding(horizontal = 10.dp, vertical = 6.dp),
          ) {
            Text(
              text = if (deletingThis) "确认删除" else "删除",
              style = Ds.small,
              color = if (canDelete) Ds.danger else Ds.inkSoft,
            )
          }
        }
        if (deletingThis && canDelete) {
          Row(
            Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(text = "删除后用到该分类的流水和规则会归入「其他」", style = Ds.micro, color = Ds.inkSoft)
          }
        }
      }
    }
    if (index < list.size - 1) Hairline(Modifier.padding(horizontal = 14.dp))
  }

  if (list.isEmpty()) {
    Text(
      text = "还没有分类，先在上方添加一个",
      style = Ds.small,
      color = Ds.inkSoft,
      modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
      textAlign = TextAlign.Center,
    )
  }
  }
}

/** 列表行里的小箭头按钮：置顶 / 置底时禁用。 */
@Composable
private fun MoveButton(symbol: String, enabled: Boolean, onClick: () -> Unit) {
  Box(
    Modifier
      .size(32.dp)
      .clip(RoundedCornerShape(100.dp))
      .background(if (enabled) Ds.fieldFill else Color.Transparent)
      .clickable(enabled = enabled) { onClick() },
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = symbol,
      style = Ds.captionStrong,
      color = if (enabled) Ds.ink else Ds.inkSoft,
      textAlign = TextAlign.Center,
    )
  }
}
