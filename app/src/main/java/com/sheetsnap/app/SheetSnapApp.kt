package com.sheetsnap.app

import android.app.Application
import android.util.Log
import org.opencv.android.OpenCVLoader

class SheetSnapApp : Application() {

    override fun onCreate() {
        super.onCreate()
        configureXmlStreamingForPoi()
        initOpenCv()
    }

    private fun configureXmlStreamingForPoi() {
        // Ensure Apache POI / XMLBeans resolves Aalto StAX cleanly on Android
        System.setProperty(
            "javax.xml.stream.XMLInputFactory",
            "com.fasterxml.aalto.stax.InputFactoryImpl"
        )
        System.setProperty(
            "javax.xml.stream.XMLOutputFactory",
            "com.fasterxml.aalto.stax.OutputFactoryImpl"
        )
        System.setProperty(
            "javax.xml.stream.XMLEventFactory",
            "com.fasterxml.aalto.stax.EventFactoryImpl"
        )
        System.setProperty("org.apache.poi.util.POILogger", "org.apache.poi.util.NullLogger")
    }

    private fun initOpenCv() {
        val loaded = OpenCVLoader.initLocal()
        if (!loaded) {
            Log.e(TAG, "Failed to initialize OpenCV native library")
        } else {
            Log.i(TAG, "OpenCV initialized successfully")
        }
    }

    companion object {
        private const val TAG = "SheetSnapApp"
    }
}
