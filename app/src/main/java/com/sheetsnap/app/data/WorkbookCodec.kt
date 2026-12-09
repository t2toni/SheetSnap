package com.sheetsnap.app.data

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.sheetsnap.app.model.WorkbookData

object WorkbookCodec {
    private val gson: Gson = GsonBuilder().create()

    fun encode(workbook: WorkbookData): String = gson.toJson(workbook)

    fun decode(json: String): WorkbookData = gson.fromJson(json, WorkbookData::class.java)
}
