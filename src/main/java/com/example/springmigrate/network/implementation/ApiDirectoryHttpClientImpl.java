package com.example.springmigrate.network.implementation;

import com.example.springmigrate.config.utils.RetrofitClient;
import com.example.springmigrate.dto.DirectoryFilterNodeDto;
import com.example.springmigrate.dto.DirectoryNodeDto;
import com.example.springmigrate.dto.PaginatedListDto;
import com.example.springmigrate.network.IDirectoryHttpClient;
import lombok.extern.log4j.Log4j2;
import okhttp3.ResponseBody;
import org.springframework.stereotype.Component;
import retrofit2.Call;
import retrofit2.Response;

import java.io.IOException;
import java.util.List;

@Component
@Log4j2
public class ApiDirectoryHttpClientImpl {

    private final IDirectoryHttpClient httpClient;

    public ApiDirectoryHttpClientImpl(RetrofitClient retrofitClient) {
        httpClient = retrofitClient.getInstance()
                .create(IDirectoryHttpClient.class);
    }

    public List<DirectoryNodeDto> apiFindDirectories() throws IOException {

        Call<List<DirectoryNodeDto>> call = httpClient.finDirectories();
        Response<List<DirectoryNodeDto>> response = call.execute();

        ////loginfo("#apiFindDirectories: {}", response.code());
        if (!response.isSuccessful()) {
            closeErrorBody(response);
            return null;
        }

        return response.body();
    }

    public List<DirectoryNodeDto> apiCreateDirectoryHierarchicallyLogical(List<DirectoryNodeDto> dtos) throws IOException {

        Call<List<DirectoryNodeDto>> call = httpClient.createDirectoryHierarchicallyLogical(dtos);
        Response<List<DirectoryNodeDto>> response = call.execute();

        if (!response.isSuccessful()) {
            log.error("POST directories/create-all/logical respondio codigo HTTP {} para los directorios {}. Cuerpo de error: {}",
                    response.code(), dtos, readErrorBody(response));
            closeErrorBody(response);
            return null;
        }

        return response.body();
    }


    public DirectoryNodeDto apiFindDirectoryById(String id) throws IOException {

        Call<DirectoryNodeDto> call = httpClient.findDirectoryById(id);
        Response<DirectoryNodeDto> response = call.execute();

        //loginfo("#apiFindDirectoryById: {}", response.code());
        if (!response.isSuccessful()) {
            closeErrorBody(response);
            return null;
        }

        return response.body();
    }


    public DirectoryNodeDto apiUpdateDirectory(DirectoryNodeDto dto) throws IOException {

        Call<DirectoryNodeDto> call = httpClient.updateDirectory(dto.getId(), dto);
        Response<DirectoryNodeDto> response = call.execute();

        //loginfo("#apiUpdateDirectory: {}", response.code());
        if (!response.isSuccessful()) {
            closeErrorBody(response);
            return null;
        }

        return response.body();
    }


    public List<DirectoryNodeDto> apiSearchAllDirectoriesByFilter(DirectoryFilterNodeDto dtos) throws IOException {

        log.debug("POST directories/searchAll body={}", dtos);

        Call<PaginatedListDto<DirectoryNodeDto>> call = httpClient.searchAllDirectoriesByFilter(dtos);
        Response<PaginatedListDto<DirectoryNodeDto>> response = call.execute();

        if (!response.isSuccessful() || response.body() == null) {
            log.error("POST directories/searchAll respondió código HTTP {} para el filtro {}. Cuerpo de error: {}",
                    response.code(), dtos, readErrorBody(response));
            closeErrorBody(response);
            return null;
        }

        return response.body().getResults();
    }

    public DirectoryNodeDto apiSearchDirectoryByFilter(DirectoryFilterNodeDto dto) throws IOException {

        Call<DirectoryNodeDto> call = httpClient.searchDirectoryByFilter(dto);
        Response<DirectoryNodeDto> response = call.execute();

        //loginfo("#apiSearchDirectoryByFilter: {}", response.code());
        if (!response.isSuccessful()) {
            closeErrorBody(response);
            return null;
        }

        return response.body();
    }


    public void apiDeleteDirectoryById(String id) throws IOException {

        Call<ResponseBody> call = httpClient.deleteDirectoryById(id);
        Response<ResponseBody> response = call.execute();
        //loginfo("#apiDeleteDirectoryById: {}", response.code());
        closeErrorBody(response);
    }

    public void apiDeleteDirectoryHardById(String id) throws IOException {

        Call<ResponseBody> call = httpClient.deleteDirectoryHardById(id);
        Response<ResponseBody> response = call.execute();

        //loginfo("#apiDeleteDirectoryHardById: {}", response.code());
        closeErrorBody(response);
    }

    /**
     * Closes the error body of a Retrofit response, if present, releasing the underlying
     * connection back to the OkHttp pool. Without this, every non-successful response leaks
     * a connection.
     *
     * @param response Retrofit response
     */
    private static void closeErrorBody(Response<?> response) {
        if (response.errorBody() != null) {
            response.errorBody().close();
        }
    }

    /**
     * Reads the error body as text for diagnostic logging. Does not close it; the caller is
     * still responsible for calling {@link #closeErrorBody(Response)} afterwards.
     *
     * @param response Retrofit response
     * @return error body content, or a placeholder if there is none or it could not be read
     */
    private static String readErrorBody(Response<?> response) {
        if (response.errorBody() == null) {
            return "(sin cuerpo)";
        }
        try {
            return response.errorBody().string();
        } catch (IOException ex) {
            return "(no se pudo leer el cuerpo de error: " + ex.getMessage() + ")";
        }
    }
}
