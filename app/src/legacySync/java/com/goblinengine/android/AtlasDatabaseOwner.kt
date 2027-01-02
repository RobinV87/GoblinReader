package com.goblinengine.android

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.Closeable

/** Standalone-only subset of the Engine database owner for Atlas. The
 * shared catalogue store uses only read, transaction and close. */
internal data class DatabaseOptions(val name: String,val version: Int,val wal: Boolean=true) {
    init { require(name.length in 1..128 && name.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]*")) && version>0) }
}
internal interface DatabaseSchema {
    fun create(db: SQLiteDatabase)
    fun upgrade(db: SQLiteDatabase,oldVersion: Int,newVersion: Int)
}
internal class GoblinDatabase(context: Context,options: DatabaseOptions,schema: DatabaseSchema): Closeable {
    private val helper=object: SQLiteOpenHelper(context.applicationContext,options.name,null,options.version) {
        override fun onConfigure(db: SQLiteDatabase) { super.onConfigure(db); db.setForeignKeyConstraintsEnabled(true) }
        override fun onCreate(db: SQLiteDatabase)=schema.create(db)
        override fun onUpgrade(db: SQLiteDatabase,oldVersion: Int,newVersion: Int)=schema.upgrade(db,oldVersion,newVersion)
    }
    init { helper.setWriteAheadLoggingEnabled(options.wal) }
    private val lock=Any()
    private var closed=false
    private var active=0
    fun <T> read(block:(SQLiteDatabase)->T):T=synchronized(lock) {
        check(!closed); active++
        try { block(helper.readableDatabase) } finally { active-- }
    }
    fun <T> transaction(block:(SQLiteDatabase)->T):T=synchronized(lock) {
        check(!closed && active==0); active++
        try {
            val db=helper.writableDatabase
            db.beginTransactionNonExclusive()
            try { val result=block(db); db.setTransactionSuccessful(); result } finally { db.endTransaction() }
        } finally { active-- }
    }
    override fun close()=synchronized(lock) { check(active==0); if (!closed) { helper.close(); closed=true } }
}
