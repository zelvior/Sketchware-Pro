package pro.sketchware.activities.about.models;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import java.util.ArrayList;

public class AboutAppViewModel extends ViewModel {
    private final MutableLiveData<ArrayList<AboutResponseModel.CommitDetails>> commitDetailsList = new MutableLiveData<>();

    public LiveData<ArrayList<AboutResponseModel.CommitDetails>> getCommitDetailsList() {
        return commitDetailsList;
    }

    public void setCommitDetailsList(ArrayList<AboutResponseModel.CommitDetails> newCommitDetails) {
        commitDetailsList.setValue(newCommitDetails);
    }
}
